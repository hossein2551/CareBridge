package se.carebridge.audit.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import se.carebridge.audit.AuditEventRepository;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditConsumerActiveBrokerRecoveryIT {

    @Inject
    AuditMessageHandler handler;

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    @Test
    @Timeout(420)
    void shouldRecoverActiveConsumerAfterBrokerRestart()
            throws Exception {

        Object[] identity = (Object[]) entityManager
            .createNativeQuery(
                "SELECT current_database(), current_user"
            )
            .getSingleResult();

        assertEquals(
            "carebridge_audit_test_db",
            identity[0]
        );

        assertEquals(
            "carebridge_audit_user",
            identity[1]
        );

        assertEquals(0L, repository.count());

        RabbitMqFailureSupport support =
            new RabbitMqFailureSupport();

        support.verifyHealthy();

        String username = System.getenv("RABBITMQ_USER");
        String password = System.getenv("RABBITMQ_PASSWORD");

        assertNotNull(username);
        assertNotNull(password);
        assertFalse(username.isBlank());
        assertFalse(password.isBlank());

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = username;
        factory.password = Optional.of(password);
        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;

        RabbitMqConnectionManager manager =
            new RabbitMqConnectionManager();

        manager.connectionFactory = factory;

        UUID eventId = UUID.randomUUID();

        String queue =
            "carebridge.audit.active-recovery.it."
            + UUID.randomUUID();

        String exchange =
            "carebridge.audit.active-recovery.it."
            + UUID.randomUUID();

        AuditConsumer consumer =
            new AuditConsumer();

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy =
            new AuditDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = queue;
        consumer.prefetch = 1;

        consumer.retryPolicy.initialDelayMs = 1000;
        consumer.retryPolicy.maxDelayMs = 4000;
        consumer.retryPolicy.multiplier = 2.0;
        consumer.retryPolicy.jitter = 0.0;

        AuditConsumerScheduler scheduler =
            new AuditConsumerScheduler();

        scheduler.consumer = consumer;
        scheduler.schedulerEnabled = true;
        scheduler.consumerEnabled = true;

        byte[] body = """
            {
                "appointmentId": 999101,
                "healthcareUnitId": 999102,
                "appointmentTime": "2030-01-16T11:00:00",
                "status": "SCHEDULED"
            }
            """.getBytes(StandardCharsets.UTF_8);

        boolean brokerStopAttempted = false;
        boolean topologyCreated = false;

        try {

            try (
                Connection connection =
                    factory.createConnection();

                Channel channel =
                    connection.createChannel()
            ) {

                channel.exchangeDeclare(
                    exchange, "direct", true
                );

                topologyCreated = true;

                channel.queueDeclare(
                    queue, true, false, false, null
                );

                channel.queueBind(
                    queue,
                    exchange,
                    "appointment.created"
                );

                scheduler.maintainConsumer();

                assertTrue(consumer.isRunning());
                assertFalse(consumer.isPaused());

                assertEquals(
                    AuditConsumerState.RUNNING,
                    consumer.getState()
                );

                assertEquals(
                    1,
                    channel.queueDeclarePassive(queue)
                        .getConsumerCount()
                );

                assertEquals(
                    0,
                    consumer.getRetryAttempts()
                );

                System.out.println(
                    "Active consumer verified before outage"
                );
            }

            brokerStopAttempted = true;

            support.stopBroker();

            support.waitUntil(
                () -> !manager.isConnected(),
                Duration.ofSeconds(45),
                "Broker outage was not detected"
            );

            assertFalse(consumer.isRunning());

            scheduler.maintainConsumer();

            assertEquals(
                AuditConsumerState.RETRY_WAIT,
                consumer.getState()
            );

            assertTrue(consumer.isPaused());

            assertTrue(
                consumer.getRetryAttempts() >= 1
            );

            int previousAttempts =
                consumer.getRetryAttempts();

            long outageDeadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(20);

            while (consumer.getRetryAttempts()
                    <= previousAttempts
                && System.nanoTime() < outageDeadline) {

                scheduler.maintainConsumer();

                Thread.sleep(250);
            }

            assertTrue(
                consumer.getRetryAttempts()
                    > previousAttempts,
                "No retry during broker outage"
            );

            assertEquals(0L, repository.count());

            System.out.println(
                "Active consumer detected outage and entered RETRY_WAIT"
            );

            long recoveryStarted = System.nanoTime();

            support.startBroker();

            long recoveryDeadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(150);

            while (!consumer.isRunning()
                && System.nanoTime() < recoveryDeadline) {

                scheduler.maintainConsumer();

                Thread.sleep(250);
            }

            assertTrue(
                consumer.isRunning(),
                "Active consumer did not recover"
            );

            assertFalse(consumer.isPaused());

            assertEquals(
                AuditConsumerState.RUNNING,
                consumer.getState()
            );

            assertTrue(
                consumer.isChannelCleanupComplete()
            );

            System.out.println(
                "Active consumer recovered in "
                + TimeUnit.NANOSECONDS.toMillis(
                    System.nanoTime() - recoveryStarted
                )
                + " ms"
            );

            try (
                Connection connection =
                    factory.createConnection();

                Channel publisher =
                    connection.createChannel()
            ) {

                assertEquals(
                    1,
                    publisher.queueDeclarePassive(queue)
                        .getConsumerCount(),
                    "Unexpected number of consumers"
                );

                AMQP.BasicProperties properties =
                    new AMQP.BasicProperties.Builder()
                        .messageId(eventId.toString())
                        .type("AppointmentCreated")
                        .contentType("application/json")
                        .contentEncoding("UTF-8")
                        .deliveryMode(2)
                        .build();

                publisher.confirmSelect();

                publisher.basicPublish(
                    exchange,
                    "appointment.created",
                    properties,
                    body
                );

                publisher.waitForConfirmsOrDie(5000);

                support.waitUntil(
                    () -> QuarkusTransaction
                        .requiringNew()
                        .call(() ->
                            repository.existsByEventId(eventId)
                        ),
                    Duration.ofSeconds(30),
                    "Event was not processed after recovery"
                );

                support.waitUntil(
                    () -> consumer.getRetryAttempts() == 0,
                    Duration.ofSeconds(10),
                    "Retry counter was not reset"
                );

                assertEquals(
                    1,
                    publisher.queueDeclarePassive(queue)
                        .getConsumerCount()
                );

                System.out.println(
                    "Exactly one active consumer after recovery"
                );
            }

            QuarkusTransaction.requiringNew().run(() -> {

                var audit = repository
                    .findByEventId(eventId)
                    .orElseThrow();

                assertNotNull(audit.id);
                assertEquals(eventId, audit.eventId);
                assertEquals("AppointmentCreated", audit.eventType);
                assertEquals("Appointment", audit.aggregateType);
                assertEquals(999101L, audit.aggregateId);
                assertEquals("appointment.created", audit.routingKey);
                assertEquals("carebridge-api", audit.sourceService);
                assertEquals(999102L, audit.healthcareUnitId);
                assertNotNull(audit.recordedAt);
                assertEquals(1L, repository.count());
            });

            consumer.stop();
            manager.close();

            try (
                Connection connection =
                    factory.createConnection();

                Channel channel =
                    connection.createChannel()
            ) {

                var queueState =
                    channel.queueDeclarePassive(queue);

                assertEquals(
                    0,
                    queueState.getConsumerCount()
                );

                assertEquals(
                    0,
                    queueState.getMessageCount()
                );

                assertNull(
                    channel.basicGet(queue, false)
                );
            }

            System.out.println(
                "Exactly one audit event persisted after recovery"
            );

            System.out.println(
                "No remaining message or consumer after shutdown"
            );

        } finally {

            try {

                consumer.stop();
                manager.close();

            } finally {

                try {

                    if (brokerStopAttempted) {
                        support.startBroker();
                    }

                    if (topologyCreated) {

                        Connection cleanupConnection = null;

                        long cleanupDeadline =
                            System.nanoTime()
                            + TimeUnit.SECONDS.toNanos(90);

                        while (cleanupConnection == null
                            && System.nanoTime()
                                < cleanupDeadline) {

                            try {

                                cleanupConnection =
                                    factory.createConnection();

                            } catch (Exception exception) {

                                Thread.sleep(1000);
                            }
                        }

                        assertNotNull(
                            cleanupConnection,
                            "Could not reconnect for cleanup"
                        );

                        try (
                            Connection connection =
                                cleanupConnection
                        ) {

                            try (
                                Channel channel =
                                    connection.createChannel()
                            ) {

                                channel.queueDelete(queue);

                            } finally {

                                try (
                                    Channel channel =
                                        connection.createChannel()
                                ) {

                                    channel.exchangeDelete(exchange);
                                }
                            }
                        }
                    }

                } finally {

                    QuarkusTransaction
                        .requiringNew()
                        .run(() -> {
                            Object[] cleanupIdentity =
                                (Object[]) entityManager
                                    .createNativeQuery(
                                        "SELECT current_database(), current_user"
                                    ).getSingleResult();

                            assertEquals("carebridge_audit_test_db", cleanupIdentity[0]);
                            assertEquals("carebridge_audit_user", cleanupIdentity[1]);

                            entityManager.createNativeQuery(
                                "DELETE FROM audit_events WHERE event_id = :eventId"
                            ).setParameter("eventId", eventId)
                             .executeUpdate();
                        });
                }
            }
        }
    }
}

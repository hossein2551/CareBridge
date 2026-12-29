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
class AuditConsumerBrokerRecoveryIT {

    @Inject
    AuditMessageHandler handler;

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    @Test
    @Timeout(420)
    void shouldRecoverConsumerAfterBrokerRestart()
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
            "carebridge.audit.broker-recovery.it."
            + UUID.randomUUID();

        String exchange =
            "carebridge.audit.broker-recovery.it."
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
                "appointmentId": 999001,
                "healthcareUnitId": 999002,
                "appointmentTime": "2030-01-15T10:00:00",
                "status": "SCHEDULED"
            }
            """.getBytes(StandardCharsets.UTF_8);

        AuditDatabaseFailureSupport failure =
            new AuditDatabaseFailureSupport(
                entityManager,
                eventId
            );

        boolean brokerStopAttempted = false;
        boolean topologyCreated = false;

        try {

            try (
                Connection connection =
                    factory.createConnection();

                Channel publisher =
                    connection.createChannel()
            ) {

                publisher.exchangeDeclare(
                    exchange, "direct", true
                );

                topologyCreated = true;

                publisher.queueDeclare(
                    queue, true, false, false, null
                );

                publisher.queueBind(
                    queue,
                    exchange,
                    "appointment.created"
                );

                failure.enableFailure();

                scheduler.maintainConsumer();

                assertTrue(consumer.isRunning());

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
                    consumer::isPaused,
                    Duration.ofSeconds(20),
                    "Consumer did not pause"
                );

                support.waitUntil(
                    consumer::isChannelCleanupComplete,
                    Duration.ofSeconds(20),
                    "Consumer channel was not closed"
                );

                assertEquals(
                    AuditConsumerState.RETRY_WAIT,
                    consumer.getState()
                );

                assertEquals(
                    1,
                    publisher.queueDeclarePassive(queue)
                        .getMessageCount()
                );

                assertEquals(
                    0L,
                    repository.count()
                );

                System.out.println(
                    "Persistent event waiting before broker outage"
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
                "No retry attempt during broker outage"
            );

            assertEquals(
                AuditConsumerState.RETRY_WAIT,
                consumer.getState()
            );

            assertEquals(0L, repository.count());

            System.out.println(
                "Broker outage detected and retry verified"
            );

            failure.disableFailure();

            long recoveryStarted = System.nanoTime();

            support.startBroker();

            support.waitUntil(
                manager::isConnected,
                Duration.ofSeconds(120),
                "RabbitMQ connection did not recover"
            );

            long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(45);

            while (!consumer.isRunning()
                && System.nanoTime() < deadline) {

                scheduler.maintainConsumer();

                Thread.sleep(250);
            }

            assertTrue(
                consumer.isRunning(),
                "Original consumer did not recover"
            );

            support.waitUntil(
                () -> QuarkusTransaction
                    .requiringNew()
                    .call(() ->
                        repository.existsByEventId(eventId)
                    ),
                Duration.ofSeconds(30),
                "Persistent event was not processed"
            );

            support.waitUntil(
                () -> consumer.getRetryAttempts() == 0,
                Duration.ofSeconds(10),
                "Retry counter was not reset"
            );

            QuarkusTransaction.requiringNew().run(() -> {

                var audit = repository
                    .findByEventId(eventId)
                    .orElseThrow();

                assertNotNull(audit.id);
                assertEquals(eventId, audit.eventId);
                assertEquals("AppointmentCreated", audit.eventType);
                assertEquals("Appointment", audit.aggregateType);
                assertEquals(999001L, audit.aggregateId);
                assertEquals("appointment.created", audit.routingKey);
                assertEquals("carebridge-api", audit.sourceService);
                assertEquals(999002L, audit.healthcareUnitId);
                assertNotNull(audit.recordedAt);
                assertEquals(1L, repository.count());
            });

            assertTrue(consumer.isRunning());
            assertFalse(consumer.isPaused());

            System.out.println(
                "Same consumer recovered and processed event in "
                + TimeUnit.NANOSECONDS.toMillis(
                    System.nanoTime() - recoveryStarted
                )
                + " ms"
            );

            consumer.stop();
            manager.close();

            try (
                Connection connection =
                    factory.createConnection();

                Channel channel =
                    connection.createChannel()
            ) {

                assertEquals(
                    0,
                    channel.queueDeclarePassive(queue)
                        .getMessageCount()
                );

                assertNull(
                    channel.basicGet(queue, false)
                );
            }

            System.out.println(
                "Exactly one audit event persisted"
            );

            System.out.println(
                "No remaining message after broker recovery"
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

                        long cleanupDeadline = System.nanoTime()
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

                            try (Channel channel =
                                    connection.createChannel()) {

                                channel.queueDelete(queue);
                            } finally {

                                try (Channel channel =
                                        connection.createChannel()) {

                                    channel.exchangeDelete(exchange);
                                }
                            }
                        }
                    }

                } finally {

                    try {
                        failure.disableFailure();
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
}
package se.carebridge.audit.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;
import io.quarkus.test.common.QuarkusTestResource;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.eclipse.microprofile.config.inject.ConfigProperty;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import se.carebridge.audit.AuditEventRepository;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
@TestProfile(AuditSchedulerTestProfile.class)
@QuarkusTestResource(
    value = AuditSchedulerTestResource.class,
    restrictToAnnotatedClass = true
)
class AuditSchedulerRecoveryIT {

    @Inject
    AuditConsumer consumer;

    @Inject
    RabbitMqConnectionManager connectionManager;

    @Inject
    RabbitMqConnectionFactory connectionFactory;

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    @ConfigProperty(name = "carebridge.rabbitmq.queue")
    String testQueue;

    @ConfigProperty(name = "carebridge.test.scheduler.exchange")
    String testExchange;

    @Test
    @Timeout(420)
    void shouldRecoverAutomaticallyUsingQuarkusScheduler()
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

        var config =
            org.eclipse.microprofile.config.ConfigProvider
                .getConfig();

        int configuredPort = config.getValue(
            "carebridge.rabbitmq.port",
            Integer.class
        );

        String configuredHost = config.getValue(
            "carebridge.rabbitmq.host",
            String.class
        );

        assertEquals(5673, configuredPort);
        assertEquals("127.0.0.1", configuredHost);

        System.out.println(
            "Configured RabbitMQ host: " + configuredHost
        );

        System.out.println(
            "Configured RabbitMQ port: " + configuredPort
        );

        assertEquals(0L, repository.count());

        RabbitMqFailureSupport support =
            new RabbitMqFailureSupport();

        support.verifyHealthy();

        String queue = testQueue;
        String exchange = testExchange;

        assertTrue(
            queue.startsWith(
                "carebridge.audit.scheduler.it."
            )
        );

        assertTrue(
            exchange.startsWith(
                "carebridge.audit.scheduler.it."
            )
        );

        System.out.println("Scheduler test queue: " + queue);
        System.out.println("Scheduler test exchange: " + exchange);

        UUID firstEventId = UUID.randomUUID();
        UUID secondEventId = UUID.randomUUID();

        boolean brokerStopAttempted = false;

        try {

            support.waitUntil(
                consumer::isRunning,
                Duration.ofSeconds(30),
                "Scheduler did not start the consumer"
            );

            assertEquals(
                AuditConsumerState.RUNNING,
                consumer.getState()
            );

            assertTrue(connectionManager.isConnected());

            assertSingleConsumer(queue);

            System.out.println(
                "Consumer started automatically by Quarkus Scheduler"
            );

            publishEvent(
                exchange,
                firstEventId,
                999201L
            );

            awaitAudit(
                support,
                firstEventId,
                999201L
            );

            assertEquals(1L, repository.count());

            System.out.println(
                "Event processed before broker outage"
            );

            brokerStopAttempted = true;

            support.stopBroker();

            support.waitUntil(
                () -> !connectionManager.isConnected(),
                Duration.ofSeconds(45),
                "Broker outage was not detected"
            );

            support.waitUntil(
                () -> consumer.getState()
                    == AuditConsumerState.RETRY_WAIT,
                Duration.ofSeconds(30),
                "Scheduler did not detect consumer interruption"
            );

            assertFalse(consumer.isRunning());

            support.waitUntil(
                () -> consumer.getRetryAttempts() >= 2,
                Duration.ofSeconds(30),
                "Automatic retry was not performed"
            );

            System.out.println(
                "Scheduler detected outage automatically"
            );

            System.out.println(
                "Automatic retry attempts: "
                + consumer.getRetryAttempts()
            );

            assertEquals(1L, repository.count());

            long recoveryStarted = System.nanoTime();

            support.startBroker();

            support.waitUntil(
                consumer::isRunning,
                Duration.ofSeconds(150),
                "Scheduler did not recover the consumer"
            );

            long recoveryMs =
                TimeUnit.NANOSECONDS.toMillis(
                    System.nanoTime() - recoveryStarted
                );

            assertEquals(
                AuditConsumerState.RUNNING,
                consumer.getState()
            );

            assertFalse(consumer.isPaused());
            assertTrue(connectionManager.isConnected());
            assertTrue(consumer.isChannelCleanupComplete());

            assertSingleConsumer(queue);

            System.out.println(
                "Automatic scheduler recovery completed in "
                + recoveryMs + " ms"
            );

            publishEvent(
                exchange,
                secondEventId,
                999202L
            );

            awaitAudit(
                support,
                secondEventId,
                999202L
            );

            support.waitUntil(
                () -> consumer.getRetryAttempts() == 0,
                Duration.ofSeconds(10),
                "Retry counter was not reset"
            );

            QuarkusTransaction.requiringNew().run(() -> {

                assertEquals(2L, repository.count());

                assertTrue(
                    repository.existsByEventId(firstEventId)
                );

                assertTrue(
                    repository.existsByEventId(secondEventId)
                );
            });

            assertSingleConsumer(queue);

            consumer.stop();

            try (
                Connection connection =
                    connectionFactory.createConnection();

                Channel channel =
                    connection.createChannel()
            ) {

                support.waitUntil(
                    () -> {
                        try {
                            return channel.queueDeclarePassive(queue)
                                .getConsumerCount() == 0;
                        } catch (Exception exception) {
                            throw new IllegalStateException(exception);
                        }
                    },
                    Duration.ofSeconds(10),
                    "Consumer was not removed"
                );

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
                "Events processed before and after outage"
            );

            System.out.println(
                "Exactly two audit events persisted"
            );

            System.out.println(
                "No remaining messages after consumer shutdown"
            );

            System.out.println(
                "Automatic Quarkus Scheduler recovery verified"
            );

        } finally {

            try {

                consumer.stop();

            } finally {

                try {

                    if (brokerStopAttempted) {
                        support.startBroker();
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
                                "DELETE FROM audit_events WHERE event_id IN (:firstId, :secondId)"
                            )
                            .setParameter("firstId", firstEventId)
                            .setParameter("secondId", secondEventId)
                            .executeUpdate();
                        });
                }
            }
        }
    }

    private void assertSingleConsumer(String queue)
            throws Exception {

        try (
            Connection connection =
                connectionFactory.createConnection();

            Channel channel =
                connection.createChannel()
        ) {

            assertEquals(
                1,
                channel.queueDeclarePassive(queue)
                    .getConsumerCount(),
                "Expected exactly one registered consumer"
            );
        }
    }

    private void publishEvent(
            String exchange,
            UUID eventId,
            long appointmentId)
            throws Exception {

        byte[] body = """
            {
                "appointmentId": %d,
                "healthcareUnitId": 999203,
                "appointmentTime": "2030-01-17T12:00:00",
                "status": "SCHEDULED"
            }
            """.formatted(appointmentId)
                .getBytes(StandardCharsets.UTF_8);

        AMQP.BasicProperties properties =
            new AMQP.BasicProperties.Builder()
                .messageId(eventId.toString())
                .type("AppointmentCreated")
                .contentType("application/json")
                .contentEncoding("UTF-8")
                .deliveryMode(2)
                .build();

        try (
            Connection connection =
                connectionFactory.createConnection();

            Channel channel =
                connection.createChannel()
        ) {

            channel.confirmSelect();

            channel.basicPublish(
                exchange,
                "appointment.created",
                properties,
                body
            );

            channel.waitForConfirmsOrDie(5000);
        }
    }

    private void awaitAudit(
            RabbitMqFailureSupport support,
            UUID eventId,
            long appointmentId)
            throws Exception {

        support.waitUntil(
            () -> QuarkusTransaction
                .requiringNew()
                .call(() ->
                    repository.existsByEventId(eventId)
                ),
            Duration.ofSeconds(30),
            "Audit event was not persisted"
        );

        QuarkusTransaction.requiringNew().run(() -> {

            var audit = repository
                .findByEventId(eventId)
                .orElseThrow();

            assertNotNull(audit.id);
            assertEquals(eventId, audit.eventId);
            assertEquals("AppointmentCreated", audit.eventType);
            assertEquals("Appointment", audit.aggregateType);
            assertEquals(appointmentId, audit.aggregateId);
            assertEquals("appointment.created", audit.routingKey);
            assertEquals("carebridge-api", audit.sourceService);
            assertEquals(999203L, audit.healthcareUnitId);
            assertNotNull(audit.recordedAt);
        });
    }
}

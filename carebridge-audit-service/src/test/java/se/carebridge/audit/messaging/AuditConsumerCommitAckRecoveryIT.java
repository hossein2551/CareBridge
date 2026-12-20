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
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static se.carebridge.audit.messaging.AuditMessageHandler.Outcome.*;

@QuarkusTest
class AuditConsumerCommitAckRecoveryIT {

    @Inject
    AuditMessageHandler handler;

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    @Test
    @Timeout(420)
    void shouldRecoverAfterCommitBeforeAcknowledgement()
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

        AuditCommitBarrier barrier =
            new AuditCommitBarrier(handler);

        UUID eventId = UUID.randomUUID();

        String queue =
            "carebridge.audit.commit-ack.it."
            + UUID.randomUUID();

        String exchange =
            "carebridge.audit.commit-ack.it."
            + UUID.randomUUID();

        AuditConsumer consumer =
            new AuditConsumer();

        consumer.connectionManager = manager;
        consumer.messageHandler = barrier;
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
                "appointmentId": 999301,
                "healthcareUnitId": 999302,
                "appointmentTime": "2030-01-18T13:00:00",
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

                assertEquals(
                    1,
                    channel.queueDeclarePassive(queue)
                        .getConsumerCount()
                );

                AMQP.BasicProperties properties =
                    new AMQP.BasicProperties.Builder()
                        .messageId(eventId.toString())
                        .type("AppointmentCreated")
                        .contentType("application/json")
                        .contentEncoding("UTF-8")
                        .deliveryMode(2)
                        .build();

                channel.confirmSelect();

                channel.basicPublish(
                    exchange,
                    "appointment.created",
                    properties,
                    body
                );

                channel.waitForConfirmsOrDie(5000);
            }

            System.out.println(
                "Exactly one persistent event published"
            );

            assertTrue(
                barrier.awaitFirstCommit(
                    Duration.ofSeconds(30)
                ),
                "First processing did not reach commit barrier"
            );

            assertEquals(
                CREATED,
                barrier.getFirstOutcome()
            );

            assertEquals(1, barrier.getDeliveryCount());

            UUID originalId = QuarkusTransaction
                .requiringNew()
                .call(() ->
                    repository.findByEventId(eventId)
                        .orElseThrow().id
                );

            Instant originalRecordedAt =
                QuarkusTransaction.requiringNew()
                    .call(() ->
                        repository.findByEventId(eventId)
                            .orElseThrow().recordedAt
                    );

            assertNotNull(originalId);
            assertNotNull(originalRecordedAt);

            QuarkusTransaction.requiringNew().run(() -> {

                assertEquals(1L, repository.count());

                var audit = repository
                    .findByEventId(eventId)
                    .orElseThrow();

                assertEquals(originalId, audit.id);
                assertEquals(eventId, audit.eventId);
                assertEquals(originalRecordedAt, audit.recordedAt);
                assertEquals("AppointmentCreated", audit.eventType);
                assertEquals("Appointment", audit.aggregateType);
                assertEquals(999301L, audit.aggregateId);
                assertEquals("appointment.created", audit.routingKey);
                assertEquals("carebridge-api", audit.sourceService);
                assertEquals(999302L, audit.healthcareUnitId);
            });

            System.out.println(
                "Database commit independently verified"
            );

            System.out.println(
                "First delivery blocked before ACK"
            );

            brokerStopAttempted = true;

            support.stopBroker();

            support.waitUntil(
                () -> !manager.isConnected(),
                Duration.ofSeconds(10),
                "Broker connection was not interrupted"
            );

            barrier.release();

            scheduler.maintainConsumer();

            assertEquals(
                AuditConsumerState.RETRY_WAIT,
                consumer.getState()
            );

            assertFalse(consumer.isRunning());

            assertTrue(
                consumer.getRetryAttempts() >= 1
            );

            System.out.println(
                "Broker stopped before first ACK"
            );

            assertEquals(1, barrier.getDeliveryCount());

            assertEquals(
                1L,
                QuarkusTransaction.requiringNew()
                    .call(() -> repository.count())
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
                "Consumer did not recover"
            );

            assertTrue(
                barrier.awaitDuplicate(
                    Duration.ofSeconds(30)
                ),
                "Original event was not delivered again"
            );

            assertEquals(
                DUPLICATE,
                barrier.getSecondOutcome()
            );

            support.waitUntil(
                () -> consumer.getRetryAttempts() == 0,
                Duration.ofSeconds(10),
                "Retry counter was not reset"
            );

            System.out.println(
                "Original event delivered again by RabbitMQ"
            );

            System.out.println(
                "First outcome: " + barrier.getFirstOutcome()
            );

            System.out.println(
                "Second outcome: " + barrier.getSecondOutcome()
            );

            System.out.println(
                "Recovery and redelivery completed in "
                + TimeUnit.NANOSECONDS.toMillis(
                    System.nanoTime() - recoveryStarted
                )
                + " ms"
            );

            QuarkusTransaction.requiringNew().run(() -> {

                var audit = repository
                    .findByEventId(eventId)
                    .orElseThrow();

                assertEquals(1L, repository.count());

                assertEquals(originalId, audit.id);
                assertEquals(originalRecordedAt, audit.recordedAt);
                assertEquals(eventId, audit.eventId);
                assertEquals("AppointmentCreated", audit.eventType);
                assertEquals("Appointment", audit.aggregateType);
                assertEquals(999301L, audit.aggregateId);
                assertEquals("appointment.created", audit.routingKey);
                assertEquals("carebridge-api", audit.sourceService);
                assertEquals(999302L, audit.healthcareUnitId);
            });

            try (
                Connection connection =
                    factory.createConnection();

                Channel channel =
                    connection.createChannel()
            ) {

                assertEquals(
                    1,
                    channel.queueDeclarePassive(queue)
                        .getConsumerCount()
                );
            }

            assertTrue(consumer.isRunning());
            assertFalse(consumer.isPaused());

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

            assertEquals(2, barrier.getDeliveryCount());

            System.out.println(
                "Exactly two delivery attempts verified"
            );

            System.out.println(
                "Exactly one audit event persisted"
            );

            System.out.println(
                "Original audit event ID and timestamp preserved"
            );

            System.out.println(
                "No remaining message or consumer"
            );

            System.out.println(
                "Commit-before-ACK recovery verified"
            );

        } finally {

            barrier.release();

            try {

                try {
                    consumer.stop();
                } finally {
                    manager.close();
                }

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
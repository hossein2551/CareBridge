package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import se.carebridge.notification.NotificationRepository;
import se.carebridge.notification.NotificationStatus;
import se.carebridge.notification.NotificationType;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static se.carebridge.notification.messaging.NotificationMessageHandler.Outcome.*;

@QuarkusTest
class NotificationConsumerCommitAckRecoveryIT {

    @Inject
    NotificationMessageHandler handler;

    @Inject
    NotificationRepository repository;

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
            "carebridge_notification_test_db",
            identity[0]
        );

        assertEquals(
            "carebridge_notification_user",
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

        NotificationCommitBarrier barrier =
            new NotificationCommitBarrier(handler);

        UUID eventId = UUID.randomUUID();

        String queue =
            "carebridge.notification.commit-ack.it."
            + UUID.randomUUID();

        String exchange =
            "carebridge.notification.commit-ack.it."
            + UUID.randomUUID();

        NotificationConsumer consumer =
            new NotificationConsumer();

        consumer.connectionManager = manager;
        consumer.messageHandler = barrier;
        consumer.deliveryPolicy =
            new NotificationDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = queue;
        consumer.prefetch = 1;

        consumer.retryPolicy.initialDelayMs = 1000;
        consumer.retryPolicy.maxDelayMs = 4000;
        consumer.retryPolicy.multiplier = 2.0;
        consumer.retryPolicy.jitter = 0.0;

        NotificationConsumerScheduler scheduler =
            new NotificationConsumerScheduler();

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

            Instant originalProcessedAt =
                QuarkusTransaction.requiringNew()
                    .call(() ->
                        repository.findByEventId(eventId)
                            .orElseThrow().processedAt
                    );

            assertNotNull(originalId);
            assertNotNull(originalProcessedAt);

            QuarkusTransaction.requiringNew().run(() -> {

                assertEquals(1L, repository.count());

                var notification = repository
                    .findByEventId(eventId)
                    .orElseThrow();

                assertEquals(
                    NotificationStatus.PROCESSED,
                    notification.status
                );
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
                NotificationConsumerState.RETRY_WAIT,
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

                var notification = repository
                    .findByEventId(eventId)
                    .orElseThrow();

                assertEquals(1L, repository.count());

                assertEquals(originalId, notification.id);

                assertEquals(
                    originalProcessedAt,
                    notification.processedAt
                );

                assertEquals(eventId, notification.eventId);

                assertEquals(
                    999301L,
                    notification.appointmentId
                );

                assertEquals(
                    999302L,
                    notification.healthcareUnitId
                );

                assertEquals(
                    LocalDateTime.of(
                        2030, 1, 18, 13, 0
                    ),
                    notification.appointmentTime
                );

                assertEquals(
                    "AppointmentCreated",
                    notification.eventType
                );

                assertEquals(
                    NotificationType.APPOINTMENT_CONFIRMATION,
                    notification.notificationType
                );

                assertEquals(
                    NotificationStatus.PROCESSED,
                    notification.status
                );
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
                "Exactly one notification persisted"
            );

            System.out.println(
                "Original notification ID and timestamp preserved"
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
                        .run(() ->
                            repository.delete(
                                "eventId", eventId
                            )
                        );
                }
            }
        }
    }
}
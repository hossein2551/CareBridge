package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import se.carebridge.notification.NotificationEntity;
import se.carebridge.notification.NotificationRepository;
import se.carebridge.notification.NotificationStatus;
import se.carebridge.notification.NotificationType;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationConsumerDatabaseIT {

    @Inject
    NotificationMessageHandler handler;

    @Inject
    NotificationRepository repository;

    @Inject
    EntityManager entityManager;

    private UUID eventId;

    @BeforeEach
    void verifyDatabaseIsolation() {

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

        eventId = UUID.randomUUID();
    }

    @AfterEach
    void cleanup() {

        if (eventId != null) {
            QuarkusTransaction.requiringNew().run(() -> {
                repository.delete("eventId", eventId);
            });
        }
    }

    @Test
    @Timeout(90)
    void shouldConsumeAndPersistRealAppointmentEvent()
            throws Exception {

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

        NotificationConsumer consumer =
            new NotificationConsumer();

        String queueName =
            "carebridge.notification.database.it."
            + UUID.randomUUID();

        String exchangeName =
            "carebridge.notification.database.it."
            + UUID.randomUUID();

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy =
            new NotificationDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = queueName;
        consumer.prefetch = 1;

        byte[] body = """
            {
                "appointmentId": 999001,
                "healthcareUnitId": 999002,
                "appointmentTime": "2030-01-15T10:00:00",
                "status": "SCHEDULED"
            }
            """.getBytes(StandardCharsets.UTF_8);

        try (
            Connection publisherConnection =
                factory.createConnection();

            Channel publisher =
                publisherConnection.createChannel()
        ) {

            publisher.exchangeDeclare(
                exchangeName,
                "direct",
                false,
                false,
                null
            );

            try {

                publisher.queueDeclare(
                    queueName,
                    false,
                    false,
                    false,
                    null
                );

                try {

                    publisher.queueBind(
                        queueName,
                        exchangeName,
                        "appointment.created"
                    );

                    consumer.start();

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
                        exchangeName,
                        "appointment.created",
                        properties,
                        body
                    );

                    publisher.waitForConfirmsOrDie(5000);

                    boolean persisted = false;

                    long deadline = System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(20);

                    while (System.nanoTime() < deadline) {

                        persisted = QuarkusTransaction
                            .requiringNew()
                            .call(() ->
                                repository.existsByEventId(eventId)
                            );

                        if (persisted) {
                            break;
                        }

                        Thread.sleep(100);
                    }

                    assertTrue(
                        persisted,
                        "Notification was not persisted"
                    );

                    QuarkusTransaction.requiringNew().run(() -> {

                        NotificationEntity notification =
                            repository.findByEventId(eventId)
                                .orElseThrow();

                        assertNotNull(notification.id);

                        assertEquals(
                            eventId,
                            notification.eventId
                        );

                        assertEquals(
                            999001L,
                            notification.appointmentId
                        );

                        assertEquals(
                            999002L,
                            notification.healthcareUnitId
                        );

                        assertEquals(
                            LocalDateTime.of(
                                2030, 1, 15, 10, 0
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

                        assertNotNull(notification.createdAt);
                        assertNotNull(notification.processedAt);

                        assertEquals(1L, repository.count());
                    });

                    assertTrue(consumer.isRunning());
                    assertFalse(consumer.isPaused());

                    consumer.stop();
                    manager.close();

                    assertNull(
                        publisher.basicGet(queueName, false),
                        "Message remained in the queue after processing"
                    );

                    System.out.println(
                        "Real RabbitMQ event persisted in PostgreSQL"
                    );

                    System.out.println(
                        "Notification fields and event ID verified"
                    );

                    System.out.println(
                        "No remaining message after consumer shutdown"
                    );

                } finally {

                    consumer.stop();
                    manager.close();
                    publisher.queueDelete(queueName);
                }

            } finally {

                publisher.exchangeDelete(exchangeName);
            }

        } finally {

            consumer.stop();
            manager.close();
        }
    }
}
package se.carebridge.audit.messaging;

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

import se.carebridge.audit.AuditEventEntity;
import se.carebridge.audit.AuditEventRepository;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditConsumerDatabaseIT {

    @Inject
    AuditMessageHandler handler;

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    private UUID eventId;

    private void verifyDatabaseIdentity() {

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
    }

    @BeforeEach
    void verifyDatabaseIsolation() {

        verifyDatabaseIdentity();

        assertEquals(0L, repository.count());

        eventId = UUID.randomUUID();
    }

    @AfterEach
    void cleanup() {

        if (eventId != null) {

            QuarkusTransaction.requiringNew().run(() -> {

                verifyDatabaseIdentity();

                entityManager.createNativeQuery(
                    "DELETE FROM audit_events WHERE event_id = :eventId"
                )
                .setParameter("eventId", eventId)
                .executeUpdate();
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

        AuditConsumer consumer = new AuditConsumer();

        String queueName =
            "carebridge.audit.database.it."
            + UUID.randomUUID();

        String exchangeName =
            "carebridge.audit.database.it."
            + UUID.randomUUID();

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy = new AuditDeliveryPolicy();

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
                        "Audit event was not persisted"
                    );

                    QuarkusTransaction.requiringNew().run(() -> {

                        AuditEventEntity audit =
                            repository.findByEventId(eventId)
                                .orElseThrow();

                        assertNotNull(audit.id);

                        assertEquals(eventId, audit.eventId);

                        assertEquals(
                            "AppointmentCreated",
                            audit.eventType
                        );

                        assertEquals(
                            "Appointment",
                            audit.aggregateType
                        );

                        assertEquals(
                            999001L,
                            audit.aggregateId
                        );

                        assertEquals(
                            "appointment.created",
                            audit.routingKey
                        );

                        assertEquals(
                            "carebridge-api",
                            audit.sourceService
                        );

                        assertEquals(
                            999002L,
                            audit.healthcareUnitId
                        );

                        assertNotNull(audit.recordedAt);

                        assertEquals(1L, repository.count());
                    });

                    assertTrue(consumer.isRunning());
                    assertFalse(consumer.isPaused());

                    consumer.stop();
                    manager.close();

                    assertNull(
                        publisher.basicGet(queueName, false),
                        "Message remained after processing"
                    );

                    System.out.println(
                        "Real RabbitMQ event persisted in PostgreSQL"
                    );

                    System.out.println(
                        "All nine audit fields and event ID verified"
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

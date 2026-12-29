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
class AuditConsumerAutomaticDatabaseRecoveryIT {

    @Inject
    AuditMessageHandler handler;

    @Inject
    AuditEventRepository repository;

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
            "carebridge_audit_test_db",
            identity[0]
        );

        assertEquals(
            "carebridge_audit_user",
            identity[1]
        );

        assertEquals(0L, repository.count());

        eventId = UUID.randomUUID();
    }

    @AfterEach
    void cleanup() {

        if (eventId != null) {
            QuarkusTransaction.requiringNew().run(() -> {
                Object[] identity = (Object[]) entityManager
                    .createNativeQuery(
                        "SELECT current_database(), current_user"
                    ).getSingleResult();

                assertEquals("carebridge_audit_test_db", identity[0]);
                assertEquals("carebridge_audit_user", identity[1]);

                entityManager.createNativeQuery(
                    "DELETE FROM audit_events WHERE event_id = :eventId"
                ).setParameter("eventId", eventId).executeUpdate();
            });
        }
    }

    @Test
    @Timeout(120)
    void shouldAutomaticallyRecoverAfterDatabaseFailure()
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

        AuditConsumer consumer =
            new AuditConsumer();

        String queueName =
            "carebridge.audit.auto-recovery.it."
            + UUID.randomUUID();

        String exchangeName =
            "carebridge.audit.auto-recovery.it."
            + UUID.randomUUID();

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy =
            new AuditDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = queueName;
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

                    var failureSupport =
                        new AuditDatabaseFailureSupport(
                            entityManager,
                            eventId
                        );

                    assertEquals(
                        AuditConsumerState.STOPPED,
                        consumer.getState()
                    );

                    try {

                    failureSupport.enableFailure();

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
                        exchangeName,
                        "appointment.created",
                        properties,
                        body
                    );

                    publisher.waitForConfirmsOrDie(5000);

                    long pauseDeadline = System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(20);

                    while (!consumer.isPaused()
                        && System.nanoTime() < pauseDeadline) {

                        Thread.sleep(100);
                    }

                    assertTrue(
                        consumer.isPaused(),
                        "Consumer did not pause after database failure"
                    );

                    assertFalse(consumer.isRunning());

                    QuarkusTransaction.requiringNew().run(() -> {

                        assertFalse(
                            repository.existsByEventId(eventId)
                        );

                        assertEquals(0L, repository.count());
                    });

                    System.out.println(
                        "Database failure caused consumer pause"
                    );

                    System.out.println(
                        "Failed transaction left no audit event"
                    );

                    com.rabbitmq.client.GetResponse recovered = null;

                    long requeueDeadline = System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(20);

                    while (System.nanoTime() < requeueDeadline) {

                        recovered = publisher.basicGet(
                            queueName,
                            false
                        );

                        if (recovered != null) {
                            break;
                        }

                        Thread.sleep(100);
                    }

                    assertNotNull(
                        recovered,
                        "Message was not automatically requeued"
                    );

                    assertEquals(
                        eventId.toString(),
                        recovered.getProps().getMessageId()
                    );

                    assertArrayEquals(
                        body,
                        recovered.getBody()
                    );

                    assertTrue(
                        recovered.getEnvelope().isRedeliver()
                    );

                    publisher.basicNack(
                        recovered.getEnvelope().getDeliveryTag(),
                        false,
                        true
                    );

                    System.out.println(
                        "Message requeued before consumer shutdown"
                    );

                    System.out.println(
                        "Original event ID and payload preserved"
                    );

                    assertEquals(
                        AuditConsumerState.RETRY_WAIT,
                        consumer.getState()
                    );

                    assertTrue(consumer.getRetryAttempts() >= 1);

                    failureSupport.disableFailure();

                    System.out.println(
                        "Database failure removed without consumer restart"
                    );

                    long recoveryStarted = System.nanoTime();

                    long recoveryDeadline = recoveryStarted
                        + TimeUnit.SECONDS.toNanos(30);

                    while (!consumer.isRunning()
                        && System.nanoTime() < recoveryDeadline) {

                        scheduler.maintainConsumer();

                        Thread.sleep(100);
                    }

                    assertTrue(
                        consumer.isRunning(),
                        "Original consumer did not recover"
                    );

                    System.out.println(
                        "Same consumer recovered in "
                        + TimeUnit.NANOSECONDS.toMillis(
                            System.nanoTime() - recoveryStarted
                        )
                        + " ms"
                    );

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

                    long ackDeadline = System.nanoTime()
                        + TimeUnit.SECONDS.toNanos(10);

                    while (consumer.getRetryAttempts() != 0
                        && System.nanoTime() < ackDeadline) {

                        Thread.sleep(100);
                    }

                    assertEquals(0, consumer.getRetryAttempts());

                    assertEquals(
                        AuditConsumerState.RUNNING,
                        consumer.getState()
                    );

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
                        "Audit event fields and event ID verified"
                    );

                    System.out.println(
                        "No remaining message after consumer shutdown"
                    );

                    System.out.println(
                        "Database recovery completed successfully"
                    );

                    } finally {

                        try {
                            consumer.stop();
                        } finally {
                            failureSupport.disableFailure();
                        }
                    }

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
package se.carebridge.outbox;

import java.io.IOException;
import java.time.Instant;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

import jakarta.inject.Inject;

import se.carebridge.messaging.RabbitMqConnectionManager;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
@TestProfile(OutboxIntegrationTestProfile.class)
class OutboxPublishingRecoveryIT {

    private static final String CONTAINER =
        "carebridge-rabbitmq-recovery-test";

    private static final String NOTIFICATION_QUEUE =
        "carebridge.notification";

    private static final String AUDIT_QUEUE =
        "carebridge.audit";

    private static final String PAYLOAD =
        "{\"appointmentId\":999002}";

    @Inject
    OutboxPublishingService publishingService;

    @Inject
    RabbitMqConnectionManager connectionManager;

    @Inject
    ObjectMapper objectMapper;

    @ConfigProperty(name = "quarkus.datasource.jdbc.url")
    String databaseUrl;

    @ConfigProperty(name = "carebridge.rabbitmq.host")
    String rabbitHost;

    @ConfigProperty(name = "carebridge.rabbitmq.port")
    int rabbitPort;

    @Test
    void shouldPreserveAndPublishEventAfterBrokerRecovery()
            throws Exception {

        assertTestEnvironment();

        Connection connection =
            connectionManager.getConnection();

        try (Channel channel = connection.createChannel()) {

            assertQueueEmpty(channel, NOTIFICATION_QUEUE);
            assertQueueEmpty(channel, AUDIT_QUEUE);
        }

        UUID eventId = createPendingEvent();

        try {

            System.out.println(
                "Created pending event: " + eventId
            );

            runDocker("stop", CONTAINER);

            System.out.println(
                "Test RabbitMQ stopped"
            );

            assertEquals(
                OutboxPublishResult.RETRY_SCHEDULED,
                publishingService.publishNextEventWithRetry()
            );

            assertPending(eventId);

            System.out.println(
                "Publication failed as expected"
            );

            System.out.println(
                "Database status during outage: PENDING"
            );

            long recoveryStarted = System.nanoTime();

            runDocker("start", CONTAINER);

            waitForHealthyContainer();

            waitForConnectionRecovery();

            double recoverySeconds =
                (System.nanoTime() - recoveryStarted)
                    / 1_000_000_000.0;

            System.out.printf(
                "Broker and connection ready after: %.2f seconds%n",
                recoverySeconds
            );

            waitUntilRetryIsDue(eventId);

            assertEquals(
                OutboxPublishResult.PUBLISHED,
                publishingService.publishNextEventWithRetry()
            );

            assertPublished(eventId);

            try (Channel channel =
                    connectionManager.getConnection()
                        .createChannel()) {

                verifyMessage(
                    channel,
                    NOTIFICATION_QUEUE,
                    eventId
                );

                verifyMessage(
                    channel,
                    AUDIT_QUEUE,
                    eventId
                );

                assertEquals(
                    OutboxPublishResult.NO_EVENT,
                    publishingService.publishNextEventWithRetry()
                );

                assertQueueEmpty(
                    channel,
                    NOTIFICATION_QUEUE
                );

                assertQueueEmpty(
                    channel,
                    AUDIT_QUEUE
                );
            }

            System.out.println(
                "Notification queue: verified"
            );

            System.out.println(
                "Audit queue: verified"
            );

            System.out.println(
                "Database status after recovery: PUBLISHED"
            );

            System.out.println(
                "No event loss in tested outage scenario"
            );

        } finally {

            try {

                runDocker("start", CONTAINER);

                waitForHealthyContainer();

            } finally {

                QuarkusTransaction.requiringNew().run(() ->
                    OutboxEventEntity.deleteById(eventId)
                );
            }
        }
    }

    private UUID createPendingEvent() {

        return QuarkusTransaction.requiringNew().call(() -> {

            assertEquals(
                0L,
                OutboxEventEntity.count(),
                "Test outbox must be empty"
            );

            OutboxEventEntity event =
                new OutboxEventEntity();

            event.aggregateType = "Appointment";
            event.aggregateId = 999002L;
            event.eventType = "AppointmentCreated";
            event.payload = PAYLOAD;
            event.status = OutboxStatus.PENDING;

            event.persistAndFlush();

            return event.id;
        });
    }

    private void assertPending(UUID eventId) {

        QuarkusTransaction.requiringNew().run(() -> {

            OutboxEventEntity event =
                OutboxEventEntity.findById(eventId);

            assertNotNull(event);

            assertEquals(
                OutboxStatus.PENDING,
                event.status
            );

            assertNull(event.publishedAt);
            assertEquals(1, event.retryCount);
            assertNotNull(event.nextRetryAt);
            assertNotNull(event.lastError);
            assertTrue(event.lastError.startsWith("TRANSIENT:"));
        });
    }

    private void assertPublished(UUID eventId) {

        QuarkusTransaction.requiringNew().run(() -> {

            OutboxEventEntity event =
                OutboxEventEntity.findById(eventId);

            assertNotNull(event);

            assertEquals(
                OutboxStatus.PUBLISHED,
                event.status
            );

            assertNotNull(event.publishedAt);
            assertEquals(1, event.retryCount);
            assertNull(event.nextRetryAt);
            assertNull(event.lastError);
        });
    }

    private void verifyMessage(
            Channel channel,
            String queue,
            UUID eventId) throws Exception {

        GetResponse message =
            channel.basicGet(queue, false);

        assertNotNull(message);

        assertEquals(
            eventId.toString(),
            message.getProps().getMessageId()
        );

        assertEquals(
            "AppointmentCreated",
            message.getProps().getType()
        );

        assertEquals(
            "appointment.created",
            message.getEnvelope().getRoutingKey()
        );

        assertEquals(
            Integer.valueOf(2),
            message.getProps().getDeliveryMode()
        );

        String actualPayload = new String(
            message.getBody(),
            StandardCharsets.UTF_8
        );

        assertEquals(
            objectMapper.readTree(PAYLOAD),
            objectMapper.readTree(actualPayload)
        );

        channel.basicAck(
            message.getEnvelope().getDeliveryTag(),
            false
        );
    }

    private void assertQueueEmpty(
            Channel channel,
            String queue) throws Exception {

        var state = channel.queueDeclarePassive(queue);

        assertEquals(0, state.getMessageCount());
        assertEquals(0, state.getConsumerCount());
    }

    private void waitUntilRetryIsDue(UUID eventId)
            throws Exception {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(310);

        while (System.nanoTime() < deadline) {

            Instant nextRetryAt =
                QuarkusTransaction.requiringNew().call(() -> {

                    OutboxEventEntity event =
                        OutboxEventEntity.findById(eventId);

                    assertNotNull(event);
                    assertEquals(OutboxStatus.PENDING, event.status);
                    assertNotNull(event.nextRetryAt);

                    return event.nextRetryAt;
                });

            if (!Instant.now().isBefore(nextRetryAt)) {

                System.out.println(
                    "Scheduled retry time reached"
                );

                return;
            }

            Thread.sleep(200);
        }

        fail("Scheduled retry time was not reached");
    }

    private void waitForConnectionRecovery()
            throws Exception {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(90);

        while (System.nanoTime() < deadline) {

            try {

                Connection connection =
                    connectionManager.getConnection();

                try (Channel channel =
                        connection.createChannel()) {

                    if (channel != null) {

                        channel.exchangeDeclarePassive(
                            "carebridge.events"
                        );

                        return;
                    }
                }

            } catch (IOException | TimeoutException e) {
                // RabbitMQ may still be recovering.
            }

            Thread.sleep(1000);
        }

        fail("RabbitMQ connection did not recover");
    }

    private void waitForHealthyContainer()
            throws Exception {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(180);

        while (System.nanoTime() < deadline) {

            String status = runDocker(
                "inspect",
                "--format",
                "{{.State.Health.Status}}",
                CONTAINER
            );

            if ("healthy".equals(status.trim())) {
                return;
            }

            Thread.sleep(2000);
        }

        fail("Test RabbitMQ did not become healthy");
    }

    private String runDocker(String... arguments)
            throws Exception {

        String[] command =
            new String[arguments.length + 1];

        command[0] = "docker";

        System.arraycopy(
            arguments, 0,
            command, 1,
            arguments.length
        );

        Process process =
            new ProcessBuilder(command)
                .redirectErrorStream(true)
                .start();

        if (!process.waitFor(60, TimeUnit.SECONDS)) {

            process.destroyForcibly();

            throw new IllegalStateException(
                "Docker command timed out"
            );
        }

        String output = new String(
            process.getInputStream().readAllBytes(),
            StandardCharsets.UTF_8
        );

        assertEquals(
            0,
            process.exitValue(),
            output
        );

        return output.trim();
    }

    private void assertTestEnvironment() {

        assertEquals(
            "jdbc:postgresql://127.0.0.1:5432/carebridge_test_db",
            databaseUrl
        );

        assertEquals("127.0.0.1", rabbitHost);
        assertEquals(5673, rabbitPort);
    }
}
package se.carebridge.outbox;

import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.junit.jupiter.api.Test;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.scheduler.Scheduler;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.junit.TestProfile;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import se.carebridge.messaging.RabbitMqConnectionManager;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
@TestProfile(OutboxSchedulerTestProfile.class)
class OutboxSchedulerRecoveryIT {

    private static final String CONTAINER =
        "carebridge-rabbitmq-recovery-test";

    private static final String NOTIFICATION_QUEUE =
        "carebridge.notification";

    private static final String AUDIT_QUEUE =
        "carebridge.audit";

    private static final int EVENT_COUNT = 5;

    @Inject
    RabbitMqConnectionManager connectionManager;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    EntityManager entityManager;

    @Inject
    Scheduler scheduler;

    @ConfigProperty(name = "quarkus.datasource.jdbc.url")
    String databaseUrl;

    @ConfigProperty(name = "carebridge.rabbitmq.host")
    String rabbitHost;

    @ConfigProperty(name = "carebridge.rabbitmq.port")
    int rabbitPort;

    @ConfigProperty(name = "carebridge.outbox.publisher.enabled")
    boolean publisherEnabled;

    @Test
    void shouldAutomaticallyResumePublishingAfterOutage()
            throws Exception {

        assertTestEnvironment();

        assertTrue(scheduler.isRunning());
        assertTrue(publisherEnabled);

        Map<UUID, Long> expectedEvents = new HashMap<>();

        try (Channel channel =
                connectionManager.getConnection()
                    .createChannel()) {

            assertQueueEmpty(channel, NOTIFICATION_QUEUE);
            assertQueueEmpty(channel, AUDIT_QUEUE);
        }

        QuarkusTransaction.requiringNew().run(() ->
            assertEquals(0L, OutboxEventEntity.count())
        );

        try {

            runDocker("stop", CONTAINER);

            assertEquals(
                "false",
                runDocker(
                    "inspect",
                    "--format",
                    "{{.State.Running}}",
                    CONTAINER
                )
            );

            System.out.println("Test RabbitMQ stopped");

            createPendingEvents(expectedEvents);

            System.out.println(
                "Created events during outage: "
                + expectedEvents.size()
            );

            waitForPersistedRetries(
                expectedEvents.keySet()
            );

            assertPendingEvents(expectedEvents.keySet());

            System.out.println(
                "All 5 events preserved during outage"
            );

            System.out.println(
                "Database status during outage: PENDING"
            );

            long recoveryStarted = System.nanoTime();

            runDocker("start", CONTAINER);

            System.out.println("Test RabbitMQ restarted");

            waitForAutomaticPublication(
                expectedEvents.keySet()
            );

            double recoverySeconds =
                (System.nanoTime() - recoveryStarted)
                    / 1_000_000_000.0;

            System.out.printf(
                "Automatic publication recovered after: %.2f seconds%n",
                recoverySeconds
            );

            waitForHealthyContainer();

            try (Channel channel =
                    connectionManager.getConnection()
                        .createChannel()) {

                verifyQueue(
                    channel,
                    NOTIFICATION_QUEUE,
                    expectedEvents
                );

                verifyQueue(
                    channel,
                    AUDIT_QUEUE,
                    expectedEvents
                );

                Thread.sleep(3000);

                assertQueueEmpty(
                    channel,
                    NOTIFICATION_QUEUE
                );

                assertQueueEmpty(
                    channel,
                    AUDIT_QUEUE
                );
            }

            assertEquals(
                EVENT_COUNT,
                countPublished(expectedEvents.keySet())
            );

            System.out.println(
                "Notification queue: 5 events verified"
            );

            System.out.println(
                "Audit queue: 5 events verified"
            );

            assertPublishedRetryState(
                expectedEvents.keySet()
            );

            System.out.println(
                "Database: all 5 events PUBLISHED"
            );

            System.out.println(
                "Retry counters preserved after recovery"
            );

            System.out.println(
                "Retry timestamps and errors cleared"
            );

            System.out.println(
                "No event loss in tested outage scenario"
            );

            System.out.println(
                "No duplicate messages during observation"
            );

            System.out.println(
                "No manual publishing calls were used"
            );

        } finally {

            try {

                runDocker("start", CONTAINER);
                waitForHealthyContainer();

            } finally {

                QuarkusTransaction.requiringNew().run(() -> {

                    for (UUID id : expectedEvents.keySet()) {
                        OutboxEventEntity.deleteById(id);
                    }
                });
            }
        }
    }

    private void createPendingEvents(
            Map<UUID, Long> expectedEvents) {

        QuarkusTransaction.requiringNew().run(() -> {

            for (int i = 0; i < EVENT_COUNT; i++) {

                long appointmentId = 999200L + i;

                OutboxEventEntity event =
                    new OutboxEventEntity();

                event.aggregateType = "Appointment";
                event.aggregateId = appointmentId;
                event.eventType = "AppointmentCreated";

                event.payload =
                    "{\"appointmentId\":"
                    + appointmentId + "}";

                event.status = OutboxStatus.PENDING;

                event.persist();

                expectedEvents.put(
                    event.id,
                    appointmentId
                );
            }

            entityManager.flush();
        });
    }

    private void assertPendingEvents(Set<UUID> eventIds) {

        QuarkusTransaction.requiringNew().run(() -> {

            for (UUID id : eventIds) {

                OutboxEventEntity event =
                    OutboxEventEntity.findById(id);

                assertNotNull(event);

                assertEquals(
                    OutboxStatus.PENDING,
                    event.status
                );

                assertNull(event.publishedAt);

                assertTrue(
                    event.retryCount >= 2,
                    "Expected repeated publication failures"
                );

                assertNotNull(event.nextRetryAt);
                assertNotNull(event.lastError);

                assertTrue(
                    event.lastError.startsWith("TRANSIENT:")
                );

                System.out.printf(
                    "Persisted retry: id=%s, count=%d, next=%s%n",
                    event.id,
                    event.retryCount,
                    event.nextRetryAt
                );
            }
        });
    }

    private void waitForPersistedRetries(
            Set<UUID> eventIds)
            throws InterruptedException {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(120);

        long previousCount = -1;

        while (System.nanoTime() < deadline) {

            long retried = QuarkusTransaction
                .requiringNew().call(() ->

                    OutboxEventEntity.count(
                        "id in ?1 and status = ?2 "
                            + "and retryCount >= 2 "
                            + "and nextRetryAt is not null "
                            + "and lastError is not null",
                        eventIds,
                        OutboxStatus.PENDING
                    )
                );

            if (retried != previousCount) {

                System.out.printf(
                    "Events with repeated persisted retries: %d/%d%n",
                    retried,
                    EVENT_COUNT
                );

                previousCount = retried;
            }

            if (retried == EVENT_COUNT) {
                return;
            }

            Thread.sleep(250);
        }

        fail("Repeated retry information was not persisted");
    }

    private void assertPublishedRetryState(
            Set<UUID> eventIds) {

        QuarkusTransaction.requiringNew().run(() -> {

            for (UUID id : eventIds) {

                OutboxEventEntity event =
                    OutboxEventEntity.findById(id);

                assertNotNull(event);

                assertEquals(
                    OutboxStatus.PUBLISHED,
                    event.status
                );

                assertNotNull(event.publishedAt);

                assertTrue(
                    event.retryCount >= 2,
                    "Retry history must be preserved"
                );

                assertNull(event.nextRetryAt);
                assertNull(event.lastError);

                System.out.printf(
                    "Recovered event: id=%s, retryCount=%d%n",
                    event.id,
                    event.retryCount
                );
            }
        });
    }

    private long countPublished(Set<UUID> eventIds) {

        return QuarkusTransaction.requiringNew().call(() ->
            OutboxEventEntity.count(
                "id in ?1 and status = ?2",
                eventIds,
                OutboxStatus.PUBLISHED
            )
        );
    }

    private void waitForAutomaticPublication(
            Set<UUID> eventIds)
            throws InterruptedException {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(180);

        long previousCount = -1;

        while (System.nanoTime() < deadline) {

            long published = countPublished(eventIds);

            if (published != previousCount) {

                System.out.println(
                    "Published events: "
                    + published + "/" + EVENT_COUNT
                );

                previousCount = published;
            }

            if (published == EVENT_COUNT) {
                return;
            }

            Thread.sleep(500);
        }

        fail("Automatic publication did not recover");
    }

    private void verifyQueue(
            Channel channel,
            String queue,
            Map<UUID, Long> expectedEvents)
            throws Exception {

        Set<UUID> receivedIds = new HashSet<>();

        for (int i = 0; i < EVENT_COUNT; i++) {

            GetResponse message =
                channel.basicGet(queue, false);

            assertNotNull(
                message,
                "Missing message in " + queue
            );

            UUID eventId = UUID.fromString(
                message.getProps().getMessageId()
            );

            assertTrue(
                expectedEvents.containsKey(eventId)
            );

            assertTrue(
                receivedIds.add(eventId),
                "Duplicate event ID in " + queue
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
                "application/json",
                message.getProps().getContentType()
            );

            assertEquals(
                Integer.valueOf(2),
                message.getProps().getDeliveryMode()
            );

            String payload = new String(
                message.getBody(),
                StandardCharsets.UTF_8
            );

            var actualJson =
                objectMapper.readTree(payload);

            assertTrue(actualJson.isObject());
            assertEquals(1, actualJson.size());
            assertTrue(actualJson.has("appointmentId"));

            var appointmentIdNode =
                actualJson.get("appointmentId");

            assertTrue(
                appointmentIdNode.isIntegralNumber()
            );

            assertTrue(
                appointmentIdNode.canConvertToLong()
            );

            assertEquals(
                expectedEvents.get(eventId).longValue(),
                appointmentIdNode.longValue()
            );

            channel.basicAck(
                message.getEnvelope().getDeliveryTag(),
                false
            );
        }

        assertEquals(
            expectedEvents.keySet(),
            receivedIds
        );
    }

    private void assertQueueEmpty(
            Channel channel,
            String queue) throws Exception {

        var state = channel.queueDeclarePassive(queue);

        assertEquals(0, state.getMessageCount());
        assertEquals(0, state.getConsumerCount());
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

            if ("healthy".equals(status)) {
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

        QuarkusTransaction.requiringNew().run(() -> {

            Object actualDatabase = entityManager
                .createNativeQuery(
                    "SELECT current_database()"
                )
                .getSingleResult();

            assertEquals(
                "carebridge_test_db",
                actualDatabase
            );
        });
    }
}
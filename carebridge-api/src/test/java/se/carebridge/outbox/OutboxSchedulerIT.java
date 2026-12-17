package se.carebridge.outbox;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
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
class OutboxSchedulerIT {

    private static final String NOTIFICATION_QUEUE =
        "carebridge.notification";

    private static final String AUDIT_QUEUE =
        "carebridge.audit";

    private static final int EVENT_COUNT = 7;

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

    @ConfigProperty(name = "carebridge.outbox.publisher.batch-size")
    int batchSize;

    @Test
    void shouldAutomaticallyPublishAllPendingEvents()
            throws Exception {

        assertTestEnvironment();

        assertTrue(scheduler.isRunning());
        assertTrue(publisherEnabled);
        assertEquals(3, batchSize);

        List<UUID> eventIds = new ArrayList<>();
        Map<UUID, Long> expectedPayloads = new HashMap<>();

        try (Channel channel =
                connectionManager.getConnection()
                    .createChannel()) {

            assertQueueEmpty(channel, NOTIFICATION_QUEUE);
            assertQueueEmpty(channel, AUDIT_QUEUE);

            try {

                long started = System.nanoTime();

                QuarkusTransaction.requiringNew().run(() -> {

                    assertEquals(
                        0L,
                        OutboxEventEntity.count(),
                        "Test outbox must be empty"
                    );

                    for (int i = 0; i < EVENT_COUNT; i++) {

                        long appointmentId = 999100L + i;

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

                        eventIds.add(event.id);

                        expectedPayloads.put(
                            event.id,
                            appointmentId
                        );
                    }

                    entityManager.flush();
                });

                System.out.println(
                    "Created pending events: "
                    + eventIds.size()
                );

                waitForPublication(eventIds);

                double elapsedSeconds =
                    (System.nanoTime() - started)
                        / 1_000_000_000.0;

                System.out.printf(
                    "All events published automatically after: %.2f seconds%n",
                    elapsedSeconds
                );

                verifyQueue(
                    channel,
                    NOTIFICATION_QUEUE,
                    expectedPayloads
                );

                verifyQueue(
                    channel,
                    AUDIT_QUEUE,
                    expectedPayloads
                );

                // Allow additional scheduler executions.
                Thread.sleep(3000);

                assertQueueEmpty(
                    channel,
                    NOTIFICATION_QUEUE
                );

                assertQueueEmpty(
                    channel,
                    AUDIT_QUEUE
                );

                assertEquals(
                    EVENT_COUNT,
                    countPublished(eventIds)
                );

                System.out.println(
                    "Notification queue: 7 events verified"
                );

                System.out.println(
                    "Audit queue: 7 events verified"
                );

                System.out.println(
                    "Database: all 7 events PUBLISHED"
                );

                System.out.println(
                    "No duplicate messages during observation"
                );

                System.out.println(
                    "No manual publishing calls were used"
                );

            } finally {

                QuarkusTransaction.requiringNew().run(() -> {

                    for (UUID id : eventIds) {
                        OutboxEventEntity.deleteById(id);
                    }
                });
            }
        }
    }

    private void waitForPublication(List<UUID> eventIds)
            throws InterruptedException {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(60);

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

            Thread.sleep(200);
        }

        fail("Scheduler did not publish all events in time");
    }

    private long countPublished(List<UUID> eventIds) {

        return QuarkusTransaction.requiringNew().call(() ->
            OutboxEventEntity.count(
                "id in ?1 and status = ?2",
                eventIds,
                OutboxStatus.PUBLISHED
            )
        );
    }

    private void verifyQueue(
            Channel channel,
            String queue,
            Map<UUID, Long> expectedPayloads)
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
                expectedPayloads.containsKey(eventId),
                "Unexpected event ID"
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

            var actualJson = objectMapper.readTree(payload);

            assertTrue(actualJson.isObject());
            assertEquals(1, actualJson.size());
            assertTrue(actualJson.has("appointmentId"));

            var appointmentIdNode =
                actualJson.get("appointmentId");

            assertTrue(appointmentIdNode.isIntegralNumber());
            assertTrue(appointmentIdNode.canConvertToLong());

            assertEquals(
                expectedPayloads.get(eventId).longValue(),
                appointmentIdNode.longValue()
            );

            channel.basicAck(
                message.getEnvelope().getDeliveryTag(),
                false
            );
        }

        assertEquals(
            expectedPayloads.keySet(),
            receivedIds
        );
    }

    private void assertQueueEmpty(
            Channel channel,
            String queue) throws Exception {

        var state = channel.queueDeclarePassive(queue);

        assertEquals(
            0,
            state.getMessageCount(),
            "Queue must be empty: " + queue
        );

        assertEquals(
            0,
            state.getConsumerCount()
        );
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
                .createNativeQuery("SELECT current_database()")
                .getSingleResult();

            assertEquals(
                "carebridge_test_db",
                actualDatabase
            );
        });
    }
}
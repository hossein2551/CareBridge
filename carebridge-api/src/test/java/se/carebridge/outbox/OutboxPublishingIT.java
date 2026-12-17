package se.carebridge.outbox;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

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
class OutboxPublishingIT {

    private static final String NOTIFICATION_QUEUE =
        "carebridge.notification";

    private static final String AUDIT_QUEUE =
        "carebridge.audit";

    private static final String PAYLOAD =
        "{\"appointmentId\":999001}";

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
    void shouldPublishOutboxEventToBothQueues()
            throws Exception {

        assertTestEnvironment();

        Connection connection =
            connectionManager.getConnection();

        try (Channel channel = connection.createChannel()) {

            assertQueueEmpty(channel, NOTIFICATION_QUEUE);
            assertQueueEmpty(channel, AUDIT_QUEUE);

            UUID eventId = createPendingEvent();

            try {

                assertEquals(
                    OutboxPublishResult.PUBLISHED,
                    publishingService.publishNextEventWithRetry()
                );

                QuarkusTransaction.requiringNew().run(() -> {

                    OutboxEventEntity event =
                        OutboxEventEntity.findById(eventId);

                    assertNotNull(event);

                    assertEquals(
                        OutboxStatus.PUBLISHED,
                        event.status
                    );

                    assertNotNull(event.publishedAt);
                    assertEquals(0, event.retryCount);
                    assertNull(event.lastError);
                    assertNull(event.nextRetryAt);
                });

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

                System.out.println(
                    "Verified event ID: " + eventId
                );

                System.out.println(
                    "Notification queue: verified"
                );

                System.out.println(
                    "Audit queue: verified"
                );

                System.out.println(
                    "Database status: PUBLISHED"
                );

                System.out.println(
                    "No duplicate publication on second call"
                );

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
            event.aggregateId = 999001L;
            event.eventType = "AppointmentCreated";
            event.payload = PAYLOAD;
            event.status = OutboxStatus.PENDING;

            event.persistAndFlush();

            return event.id;
        });
    }

    private void verifyMessage(
            Channel channel,
            String queue,
            UUID eventId) throws Exception {

        GetResponse message =
            channel.basicGet(queue, false);

        assertNotNull(
            message,
            "Expected message in " + queue
        );

        assertEquals(
            eventId.toString(),
            message.getProps().getMessageId()
        );

        assertEquals(
            "AppointmentCreated",
            message.getProps().getType()
        );

        assertEquals(
            "application/json",
            message.getProps().getContentType()
        );

        assertEquals(
            Integer.valueOf(2),
            message.getProps().getDeliveryMode()
        );

        assertEquals(
            "appointment.created",
            message.getEnvelope().getRoutingKey()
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

        assertEquals(
            0,
            state.getMessageCount(),
            "Queue must be empty: " + queue
        );

        assertEquals(
            0,
            state.getConsumerCount(),
            "Queue must have no active consumers: " + queue
        );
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
package se.carebridge.messaging;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;

class RabbitMqPublisherIT {

    private static final String AUDIT_QUEUE =
        "carebridge.audit";

    private static final String NOTIFICATION_QUEUE =
        "carebridge.notification";

    private static final String PAYLOAD = """
        {
            "appointmentId": 1001,
            "healthcareUnitId": 10,
            "appointmentTime": "2027-01-15T10:00:00",
            "status": "SCHEDULED"
        }
        """;

    private RabbitMqConnectionManager manager;
    private RabbitMqPublisher publisher;

    @BeforeEach
    void setUp() throws Exception {

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = System.getenv()
            .getOrDefault("RABBITMQ_USER", "carebridge");

        factory.password = Optional.ofNullable(
            System.getenv("RABBITMQ_PASSWORD")
        );

        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;

        manager = new RabbitMqConnectionManager();
        manager.connectionFactory = factory;

        publisher = new RabbitMqPublisher();
        publisher.connectionManager = manager;
        publisher.exchange = "carebridge.events";
        publisher.confirmTimeout = 5000;

        try (Channel channel =
                 manager.getConnection().createChannel()) {

            assertEquals(
                0,
                channel.queueDeclarePassive(AUDIT_QUEUE)
                    .getMessageCount()
            );

            assertEquals(
                0,
                channel.queueDeclarePassive(NOTIFICATION_QUEUE)
                    .getMessageCount()
            );
        }
    }

    @AfterEach
    void tearDown() {
        if (manager != null) {
            manager.close();
        }
    }

    @Test
    void shouldPublishAppointmentCreatedToBothQueues()
            throws Exception {

        UUID eventId = UUID.randomUUID();

        publisher.publish(
            eventId,
            "appointment.created",
            "AppointmentCreated",
            PAYLOAD
        );

        try (Channel channel =
                 manager.getConnection().createChannel()) {

            GetResponse auditMessage =
                channel.basicGet(AUDIT_QUEUE, true);

            GetResponse notificationMessage =
                channel.basicGet(NOTIFICATION_QUEUE, true);

            verifyMessage(
                auditMessage,
                eventId,
                "appointment.created",
                "AppointmentCreated"
            );

            verifyMessage(
                notificationMessage,
                eventId,
                "appointment.created",
                "AppointmentCreated"
            );

            assertNull(channel.basicGet(AUDIT_QUEUE, true));

            assertNull(
                channel.basicGet(NOTIFICATION_QUEUE, true)
            );
        }
    }

    @Test
    void shouldPublishAppointmentUpdatedOnlyToAuditQueue()
            throws Exception {

        UUID eventId = UUID.randomUUID();

        publisher.publish(
            eventId,
            "appointment.updated",
            "AppointmentUpdated",
            PAYLOAD
        );

        try (Channel channel =
                 manager.getConnection().createChannel()) {

            GetResponse auditMessage =
                channel.basicGet(AUDIT_QUEUE, true);

            verifyMessage(
                auditMessage,
                eventId,
                "appointment.updated",
                "AppointmentUpdated"
            );

            assertNull(
                channel.basicGet(NOTIFICATION_QUEUE, true)
            );

            assertNull(channel.basicGet(AUDIT_QUEUE, true));
        }
    }


    @Test
    void shouldRejectUnroutableMessage() throws Exception {

        UUID eventId = UUID.randomUUID();

        java.io.IOException exception =
            org.junit.jupiter.api.Assertions.assertThrows(
                java.io.IOException.class,
                () -> publisher.publish(
                    eventId,
                    "unknown.event",
                    "UnknownEvent",
                    PAYLOAD
                )
            );

        org.junit.jupiter.api.Assertions.assertTrue(
            exception.getMessage().contains(
                "RabbitMQ message was not routed"
            )
        );

        try (Channel channel =
                 manager.getConnection().createChannel()) {

            assertNull(channel.basicGet(AUDIT_QUEUE, true));

            assertNull(
                channel.basicGet(NOTIFICATION_QUEUE, true)
            );
        }
    }


    @Test
    void shouldRejectPublishingAfterConnectionManagerShutdown()
            throws Exception {

        manager.close();

        IllegalStateException exception =
            org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                () -> publisher.publish(
                    UUID.randomUUID(),
                    "appointment.created",
                    "AppointmentCreated",
                    PAYLOAD
                )
            );

        assertEquals(
            "RabbitMQ connection manager is shutting down",
            exception.getMessage()
        );
    }

    private void verifyMessage(
            GetResponse message,
            UUID eventId,
            String routingKey,
            String eventType) {

        assertNotNull(message);

        assertEquals(
            eventId.toString(),
            message.getProps().getMessageId()
        );

        assertEquals(
            "application/json",
            message.getProps().getContentType()
        );

        assertEquals(
            "UTF-8",
            message.getProps().getContentEncoding()
        );

        assertEquals(
            2,
            message.getProps().getDeliveryMode()
        );

        assertEquals(
            eventType,
            message.getProps().getType()
        );

        assertEquals(
            routingKey,
            message.getEnvelope().getRoutingKey()
        );

        assertEquals(
            "carebridge.events",
            message.getEnvelope().getExchange()
        );

        assertEquals(
            PAYLOAD,
            new String(
                message.getBody(),
                StandardCharsets.UTF_8
            )
        );
    }
}
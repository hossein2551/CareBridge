package se.carebridge.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class RabbitMqPublisherVersionTest {

    @Test
    void publishesVersionedEventWithOriginalMetadata()
            throws Exception {

        var manager = mock(RabbitMqConnectionManager.class);
        var connection = mock(Connection.class);
        var channel = mock(Channel.class);

        when(manager.getConnection()).thenReturn(connection);
        when(connection.createChannel()).thenReturn(channel);

        var publisher = new RabbitMqPublisher();

        publisher.connectionManager = manager;
        publisher.exchange = "carebridge.events";
        publisher.confirmTimeout = 5000L;

        UUID eventId = UUID.randomUUID();

        String payload = """
            {
              "appointmentId": 1,
              "healthcareUnitId": 2,
              "appointmentTime": "2027-01-15T10:00:00",
              "status": "SCHEDULED"
            }
            """;

        publisher.publish(
            eventId,
            "appointment.created",
            "AppointmentCreated",
            payload
        );

        var properties = ArgumentCaptor.forClass(
            AMQP.BasicProperties.class
        );

        var body = ArgumentCaptor.forClass(byte[].class);

        InOrder order = inOrder(channel);

        order.verify(channel).confirmSelect();

        order.verify(channel).basicPublish(
            eq("carebridge.events"),
            eq("appointment.created"),
            eq(true),
            properties.capture(),
            body.capture()
        );

        order.verify(channel).waitForConfirmsOrDie(5000L);
        order.verify(channel).close();

        var message = properties.getValue();

        assertEquals(1, message.getHeaders().get("event-version"));
        assertEquals(eventId.toString(), message.getMessageId());
        assertEquals("AppointmentCreated", message.getType());
        assertEquals("application/json", message.getContentType());
        assertEquals("UTF-8", message.getContentEncoding());
        assertEquals(2, message.getDeliveryMode());

        assertArrayEquals(
            payload.getBytes(StandardCharsets.UTF_8),
            body.getValue()
        );
    }
}

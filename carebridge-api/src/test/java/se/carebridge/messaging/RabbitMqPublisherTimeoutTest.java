package se.carebridge.messaging;

import java.util.UUID;
import java.util.concurrent.TimeoutException;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import se.carebridge.outbox.OutboxFailureClassifier;
import se.carebridge.outbox.OutboxFailureType;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class RabbitMqPublisherTimeoutTest {

    @Test
    void confirmTimeoutAllowsRetryWithSameEventId()
            throws Exception {

        var manager = mock(RabbitMqConnectionManager.class);
        var connection = mock(Connection.class);
        var firstChannel = mock(Channel.class);
        var secondChannel = mock(Channel.class);

        when(manager.getConnection()).thenReturn(connection);

        when(connection.createChannel())
            .thenReturn(firstChannel, secondChannel);

        doThrow(new TimeoutException("Confirm timed out"))
            .when(firstChannel).waitForConfirmsOrDie(5000L);

        var publisher = new RabbitMqPublisher();

        publisher.connectionManager = manager;
        publisher.exchange = "carebridge.events";
        publisher.confirmTimeout = 5000L;

        UUID eventId = UUID.randomUUID();

        var failure = assertThrows(
            TimeoutException.class,
            () -> publisher.publish(
                eventId,
                "appointment.created",
                "AppointmentCreated",
                "{}"
            )
        );

        assertEquals(
            OutboxFailureType.TRANSIENT,
            new OutboxFailureClassifier().classify(failure)
        );

        verify(firstChannel).close();

        assertDoesNotThrow(() -> publisher.publish(
            eventId,
            "appointment.created",
            "AppointmentCreated",
            "{}"
        ));

        var firstProperties =
            ArgumentCaptor.forClass(AMQP.BasicProperties.class);

        var secondProperties =
            ArgumentCaptor.forClass(AMQP.BasicProperties.class);

        verify(firstChannel).basicPublish(
            eq("carebridge.events"),
            eq("appointment.created"),
            eq(true),
            firstProperties.capture(),
            any(byte[].class)
        );

        verify(secondChannel).basicPublish(
            eq("carebridge.events"),
            eq("appointment.created"),
            eq(true),
            secondProperties.capture(),
            any(byte[].class)
        );

        assertEquals(
            eventId.toString(),
            firstProperties.getValue().getMessageId()
        );

        assertEquals(
            eventId.toString(),
            secondProperties.getValue().getMessageId()
        );

        verify(secondChannel)
            .waitForConfirmsOrDie(5000L);

        verify(secondChannel).close();
    }
}
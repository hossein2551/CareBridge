package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.CancelCallback;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.Envelope;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationConsumerStateTest {

    private NotificationConsumer consumer;
    private NotificationMessageHandler handler;
    private RabbitMqConnectionManager manager;
    private Channel channel;

    private DeliverCallback deliveryCallback;
    private CancelCallback cancelCallback;

    @BeforeEach
    void setUp() throws Exception {

        manager = mock(RabbitMqConnectionManager.class);

        Connection connection = mock(Connection.class);

        channel = mock(Channel.class);

        handler = mock(NotificationMessageHandler.class);

        when(manager.getConnection()).thenReturn(connection);
        when(connection.createChannel()).thenReturn(channel);
        when(channel.isOpen()).thenReturn(true);

        when(channel.basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            any(CancelCallback.class)
        )).thenReturn("state-test-consumer");

        consumer = new NotificationConsumer();

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy =
            new NotificationDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = "carebridge.notification";
        consumer.prefetch = 10;
    }

    @AfterEach
    void cleanup() {
        consumer.stop();
    }

    private void startConsumer() throws Exception {

        consumer.start();

        var deliveryCaptor =
            ArgumentCaptor.forClass(DeliverCallback.class);

        var cancelCaptor =
            ArgumentCaptor.forClass(CancelCallback.class);

        verify(channel).basicConsume(
            eq("carebridge.notification"),
            eq(false),
            deliveryCaptor.capture(),
            cancelCaptor.capture()
        );

        deliveryCallback = deliveryCaptor.getValue();
        cancelCallback = cancelCaptor.getValue();
    }

    private void deliver() throws Exception {

        Delivery delivery = new Delivery(
            new Envelope(
                42L,
                false,
                "carebridge.events",
                "appointment.created"
            ),
            new AMQP.BasicProperties.Builder().build(),
            new byte[0]
        );

        deliveryCallback.handle(
            "state-test-consumer",
            delivery
        );
    }

    @Test
    void shouldInitiallyBeStopped() {

        assertEquals(
            NotificationConsumerState.STOPPED,
            consumer.getState()
        );
    }

    @Test
    void shouldBecomeRunningAfterRegistration()
            throws Exception {

        startConsumer();

        assertEquals(
            NotificationConsumerState.RUNNING,
            consumer.getState()
        );

        assertTrue(consumer.isRunning());
    }

    @Test
    void shouldRemainRunningAfterSuccessfulDelivery()
            throws Exception {

        startConsumer();

        when(handler.handle(
            anyString(),
            any(AMQP.BasicProperties.class),
            any(byte[].class)
        )).thenReturn(
            NotificationMessageHandler.Outcome.CREATED
        );

        deliver();

        assertEquals(
            NotificationConsumerState.RUNNING,
            consumer.getState()
        );

        verify(channel).basicAck(42L, false);
    }

    @Test
    void shouldEnterRetryWaitAfterTransientFailure()
            throws Exception {

        startConsumer();

        when(handler.handle(
            anyString(),
            any(AMQP.BasicProperties.class),
            any(byte[].class)
        )).thenReturn(
            NotificationMessageHandler.Outcome.RETRY_REQUIRED
        );

        deliver();

        assertEquals(
            NotificationConsumerState.RETRY_WAIT,
            consumer.getState()
        );

        assertFalse(consumer.isRunning());

        verify(channel, never()).basicAck(anyLong(), anyBoolean());
    }

    @Test
    void shouldRemainRunningAfterDeadLetterRejection()
            throws Exception {

        startConsumer();

        when(handler.handle(
            anyString(),
            any(AMQP.BasicProperties.class),
            any(byte[].class)
        )).thenReturn(
            NotificationMessageHandler.Outcome.PERMANENT_FAILURE
        );

        deliver();

        assertEquals(
            NotificationConsumerState.RUNNING,
            consumer.getState()
        );

        assertTrue(consumer.isRunning());
        assertFalse(consumer.isPaused());

        verify(channel).basicReject(42L, false);
        verify(channel, never()).basicAck(anyLong(), anyBoolean());
    }

    @Test
    void shouldEnterRetryWaitAfterBrokerCancellation()
            throws Exception {

        startConsumer();

        cancelCallback.handle("state-test-consumer");

        assertEquals(
            NotificationConsumerState.RETRY_WAIT,
            consumer.getState()
        );
    }

    @Test
    void shouldEnterRetryWaitAfterAcknowledgementFailure()
            throws Exception {

        startConsumer();

        when(handler.handle(
            anyString(),
            any(AMQP.BasicProperties.class),
            any(byte[].class)
        )).thenReturn(
            NotificationMessageHandler.Outcome.CREATED
        );

        doThrow(new IOException("Controlled ACK failure"))
            .when(channel).basicAck(42L, false);

        deliver();

        assertEquals(
            NotificationConsumerState.RETRY_WAIT,
            consumer.getState()
        );
    }

    @Test
    void shouldRemainShutdownAfterRestartAttempt()
            throws Exception {

        startConsumer();

        consumer.stop();
        consumer.start();

        assertEquals(
            NotificationConsumerState.SHUTDOWN,
            consumer.getState()
        );

        assertFalse(consumer.isRunning());

        verify(manager, times(1)).getConnection();
    }
}

package se.carebridge.notification.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.CancelCallback;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationConsumerTest {

    private NotificationConsumer consumer;
    private RabbitMqConnectionManager connectionManager;
    private Connection connection;
    private Channel channel;

    @BeforeEach
    void setup() throws Exception {

        connectionManager =
            mock(RabbitMqConnectionManager.class);

        connection = mock(Connection.class);
        channel = mock(Channel.class);

        consumer = new NotificationConsumer();

        consumer.connectionManager = connectionManager;

        consumer.messageHandler =
            mock(NotificationMessageHandler.class);

        consumer.deliveryPolicy =
            new NotificationDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = "carebridge.notification";
        consumer.prefetch = 10;

        when(connectionManager.getConnection())
            .thenReturn(connection);

        when(connection.createChannel())
            .thenReturn(channel);

        when(channel.isOpen()).thenReturn(true);

        when(channel.basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            any(CancelCallback.class)
        )).thenReturn("notification-test-consumer");
    }

    @AfterEach
    void cleanup() {
        consumer.stop();
    }

    @Test
    void shouldInitiallyNotBeRunning() {

        assertFalse(consumer.isRunning());
        assertFalse(consumer.isPaused());
    }

    @Test
    void shouldNotStartWhenDisabled() throws Exception {

        consumer.enabled = false;

        consumer.start();

        assertFalse(consumer.isRunning());

        verifyNoInteractions(connectionManager);
    }

    @Test
    void shouldRegisterConsumerWithManualAck()
            throws Exception {

        consumer.start();

        assertTrue(consumer.isRunning());

        var order = inOrder(channel);

        order.verify(channel)
            .queueDeclarePassive("carebridge.notification");

        order.verify(channel).basicQos(10);

        order.verify(channel).basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            any(CancelCallback.class)
        );
    }

    @Test
    void shouldPreventDuplicateRegistration()
            throws Exception {

        consumer.start();
        consumer.start();

        verify(connection, times(1)).createChannel();

        verify(channel, times(1)).basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            any(CancelCallback.class)
        );

        assertTrue(consumer.isRunning());
    }

    @Test
    void shouldRejectInvalidPrefetch() {

        consumer.prefetch = 0;

        assertThrows(
            IllegalStateException.class,
            consumer::start
        );

        assertFalse(consumer.isRunning());

        verifyNoInteractions(connectionManager);
    }

    @Test
    void shouldRejectMissingChannel()
            throws Exception {

        when(connection.createChannel())
            .thenReturn(null);

        assertThrows(
            IOException.class,
            consumer::start
        );

        assertFalse(consumer.isRunning());
    }

    @Test
    void shouldCleanUpAfterRegistrationFailure()
            throws Exception {

        when(channel.basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            any(CancelCallback.class)
        )).thenThrow(
            new IOException("Simulated registration failure")
        );

        assertThrows(
            IOException.class,
            consumer::start
        );

        assertFalse(consumer.isRunning());

        verify(channel, org.mockito.Mockito.timeout(5000)).abort();
    }

    @Test
    void shouldStopAndPreventRestart()
            throws Exception {

        consumer.start();

        consumer.stop();

        assertFalse(consumer.isRunning());

        verify(channel).abort();

        consumer.start();

        assertFalse(consumer.isRunning());

        verify(connection, times(1)).createChannel();
    }
}

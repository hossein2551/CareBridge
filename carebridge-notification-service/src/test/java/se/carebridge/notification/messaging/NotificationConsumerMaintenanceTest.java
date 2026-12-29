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
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationConsumerMaintenanceTest {

    private NotificationConsumer consumer;
    private RabbitMqConnectionManager manager;
    private NotificationMessageHandler handler;

    private Connection connection;
    private Channel firstChannel;
    private Channel secondChannel;

    private AtomicBoolean firstChannelOpen;

    @BeforeEach
    void setUp() throws Exception {

        manager = mock(RabbitMqConnectionManager.class);
        handler = mock(NotificationMessageHandler.class);

        connection = mock(Connection.class);
        firstChannel = mock(Channel.class);
        secondChannel = mock(Channel.class);

        firstChannelOpen = new AtomicBoolean(true);

        when(manager.getConnection())
            .thenReturn(connection);

        when(connection.createChannel())
            .thenReturn(firstChannel, secondChannel);

        when(firstChannel.isOpen())
            .thenAnswer(invocation -> firstChannelOpen.get());

        when(secondChannel.isOpen())
            .thenReturn(true);

        doAnswer(invocation -> {
            firstChannelOpen.set(false);
            return null;
        }).when(firstChannel).abort();

        when(firstChannel.basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            any(CancelCallback.class)
        )).thenReturn("first-consumer");

        when(secondChannel.basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            any(CancelCallback.class)
        )).thenReturn("second-consumer");

        consumer = new NotificationConsumer();

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy =
            new NotificationDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = "carebridge.notification";
        consumer.prefetch = 10;

        consumer.retryPolicy.initialDelayMs = 10;
        consumer.retryPolicy.maxDelayMs = 100;
        consumer.retryPolicy.multiplier = 2.0;
        consumer.retryPolicy.jitter = 0.0;
    }

    @AfterEach
    void cleanup() {
        consumer.stop();
    }

    private void deliver(
            Channel channel,
            NotificationMessageHandler.Outcome outcome)
            throws Exception {

        var captor =
            ArgumentCaptor.forClass(DeliverCallback.class);

        verify(channel).basicConsume(
            eq("carebridge.notification"),
            eq(false),
            captor.capture(),
            any(CancelCallback.class)
        );

        when(handler.handle(
            anyString(),
            any(AMQP.BasicProperties.class),
            any(byte[].class)
        )).thenReturn(outcome);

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

        captor.getValue().handle(
            "test-consumer",
            delivery
        );
    }

    private void awaitRetryReady() throws Exception {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(3);

        while ((!consumer.isRetryDue()
                || !consumer.isChannelCleanupComplete())
                && System.nanoTime() - deadline < 0) {

            Thread.sleep(5);
        }

        assertTrue(consumer.isRetryDue());
        assertTrue(consumer.isChannelCleanupComplete());
    }

    @Test
    void shouldRegisterStoppedConsumer() {

        consumer.maintain();

        assertTrue(consumer.isRunning());

        assertEquals(
            NotificationConsumerState.RUNNING,
            consumer.getState()
        );
    }

    @Test
    void shouldNotRegisterDisabledConsumer()
            throws Exception {

        consumer.enabled = false;

        consumer.maintain();

        assertFalse(consumer.isRunning());

        verify(manager, never()).getConnection();
    }

    @Test
    void shouldNotRegisterRunningConsumerTwice()
            throws Exception {

        consumer.maintain();
        consumer.maintain();
        consumer.maintain();

        verify(connection, times(1)).createChannel();
    }

    @Test
    void shouldScheduleRetryAfterRegistrationFailure()
            throws Exception {

        when(manager.getConnection())
            .thenThrow(new IOException("Broker unavailable"));

        consumer.maintain();

        assertEquals(
            NotificationConsumerState.RETRY_WAIT,
            consumer.getState()
        );

        assertEquals(1, consumer.getRetryAttempts());
    }

    @Test
    void shouldRespectRetryDelay()
            throws Exception {

        consumer.retryPolicy.initialDelayMs = 300000;
        consumer.retryPolicy.maxDelayMs = 300000;

        when(manager.getConnection())
            .thenThrow(new IOException("Broker unavailable"));

        consumer.maintain();
        consumer.maintain();
        consumer.maintain();

        verify(manager, times(1)).getConnection();

        assertFalse(consumer.isRetryDue());
    }

    @Test
    void shouldRecoverAfterRegistrationFailure()
            throws Exception {

        when(manager.getConnection())
            .thenThrow(new IOException("Broker unavailable"))
            .thenReturn(connection);

        consumer.maintain();

        awaitRetryReady();

        consumer.maintain();

        assertTrue(consumer.isRunning());

        verify(manager, times(2)).getConnection();
    }

    @Test
    void shouldRecoverAfterTransientDeliveryFailure()
            throws Exception {

        consumer.maintain();

        deliver(
            firstChannel,
            NotificationMessageHandler.Outcome.RETRY_REQUIRED
        );

        awaitRetryReady();

        consumer.maintain();

        assertTrue(consumer.isRunning());
        assertFalse(consumer.isPaused());

        verify(connection, times(2)).createChannel();

        verify(firstChannel, never())
            .basicAck(anyLong(), anyBoolean());
    }

    @Test
    void shouldRemainRunningAfterPermanentFailure()
            throws Exception {

        consumer.maintain();

        deliver(
            firstChannel,
            NotificationMessageHandler.Outcome.PERMANENT_FAILURE
        );

        consumer.maintain();

        assertEquals(
            NotificationConsumerState.RUNNING,
            consumer.getState()
        );

        assertTrue(consumer.isRunning());
        assertFalse(consumer.isPaused());

        verify(firstChannel).basicReject(42L, false);
        verify(connection, times(1)).createChannel();
    }

    @Test
    void shouldResetRetryAttemptsAfterSuccessfulAck()
            throws Exception {

        consumer.maintain();

        deliver(
            firstChannel,
            NotificationMessageHandler.Outcome.RETRY_REQUIRED
        );

        awaitRetryReady();

        consumer.maintain();

        assertEquals(1, consumer.getRetryAttempts());

        deliver(
            secondChannel,
            NotificationMessageHandler.Outcome.CREATED
        );

        assertEquals(0, consumer.getRetryAttempts());

        verify(secondChannel).basicAck(42L, false);
    }

    @Test
    void shouldNeverRegisterAfterShutdown()
            throws Exception {

        consumer.stop();

        consumer.maintain();
        consumer.maintain();

        assertEquals(
            NotificationConsumerState.SHUTDOWN,
            consumer.getState()
        );

        verify(manager, never()).getConnection();
    }
}

package se.carebridge.notification.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.CancelCallback;
import com.rabbitmq.client.ShutdownListener;
import com.rabbitmq.client.ShutdownSignalException;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.AMQP;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationChannelInterruptionTest {

    private NotificationConsumer consumer;
    private NotificationMessageHandler handler;

    private Connection connection;
    private Channel firstChannel;
    private Channel secondChannel;

    private AtomicBoolean firstChannelOpen;

    @BeforeEach
    void setUp() throws Exception {

        var manager = mock(RabbitMqConnectionManager.class);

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

    private ShutdownListener getShutdownListener(
            Channel channel) {

        var captor =
            ArgumentCaptor.forClass(ShutdownListener.class);

        verify(channel).addShutdownListener(
            captor.capture()
        );

        return captor.getValue();
    }

    private void interruptChannel(
            ShutdownListener listener) {

        listener.shutdownCompleted(
            mock(ShutdownSignalException.class)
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
    void shouldRegisterShutdownListener()
            throws Exception {

        consumer.start();

        verify(firstChannel).addShutdownListener(
            any(ShutdownListener.class)
        );

        assertTrue(consumer.isRunning());
    }

    @Test
    void shouldDetectInterruptedChannelEvenWhenOpen()
            throws Exception {

        consumer.start();

        interruptChannel(
            getShutdownListener(firstChannel)
        );

        assertTrue(firstChannel.isOpen());

        assertFalse(consumer.isRunning());
    }

    @Test
    void shouldScheduleRetryAfterChannelInterruption()
            throws Exception {

        consumer.start();

        interruptChannel(
            getShutdownListener(firstChannel)
        );

        consumer.maintain();

        assertEquals(
            NotificationConsumerState.RETRY_WAIT,
            consumer.getState()
        );

        assertEquals(1, consumer.getRetryAttempts());

        verify(firstChannel, timeout(5000)).abort();
    }

    @Test
    void shouldIgnoreDeliveriesFromInterruptedChannel()
            throws Exception {

        consumer.start();

        var captor =
            ArgumentCaptor.forClass(DeliverCallback.class);

        verify(firstChannel).basicConsume(
            eq("carebridge.notification"),
            eq(false),
            captor.capture(),
            any(CancelCallback.class)
        );

        interruptChannel(
            getShutdownListener(firstChannel)
        );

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
            "first-consumer",
            delivery
        );

        verifyNoInteractions(handler);

        verify(firstChannel, never())
            .basicAck(anyLong(), anyBoolean());
    }

    @Test
    void shouldIgnoreShutdownSignalFromOldChannel()
            throws Exception {

        consumer.start();

        ShutdownListener oldListener =
            getShutdownListener(firstChannel);

        interruptChannel(oldListener);

        consumer.maintain();

        awaitRetryReady();

        consumer.maintain();

        assertTrue(consumer.isRunning());

        interruptChannel(oldListener);

        assertTrue(consumer.isRunning());

        assertEquals(
            NotificationConsumerState.RUNNING,
            consumer.getState()
        );

        verify(connection, times(2)).createChannel();
    }
}
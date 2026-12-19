package se.carebridge.notification.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.CancelCallback;
import com.rabbitmq.client.ShutdownListener;
import com.rabbitmq.client.ShutdownSignalException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationChannelCleanupRetryTest {

    private NotificationConsumer consumer;
    private Connection connection;
    private Channel firstChannel;
    private Channel secondChannel;

    private AtomicBoolean firstChannelOpen;
    private AtomicInteger abortAttempts;

    @BeforeEach
    void setUp() throws Exception {

        var manager = mock(RabbitMqConnectionManager.class);

        connection = mock(Connection.class);
        firstChannel = mock(Channel.class);
        secondChannel = mock(Channel.class);

        firstChannelOpen = new AtomicBoolean(true);
        abortAttempts = new AtomicInteger(0);

        when(manager.getConnection())
            .thenReturn(connection);

        when(connection.createChannel())
            .thenReturn(firstChannel, secondChannel);

        when(firstChannel.isOpen())
            .thenAnswer(invocation -> firstChannelOpen.get());

        when(secondChannel.isOpen())
            .thenReturn(true);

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
        consumer.messageHandler =
            mock(NotificationMessageHandler.class);

        consumer.deliveryPolicy =
            new NotificationDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = "carebridge.notification";
        consumer.prefetch = 10;

        consumer.retryPolicy.initialDelayMs = 20;
        consumer.retryPolicy.maxDelayMs = 100;
        consumer.retryPolicy.multiplier = 2.0;
        consumer.retryPolicy.jitter = 0.0;
    }

    @AfterEach
    void cleanup() {
        consumer.stop();
    }

    private void interruptChannel() throws Exception {

        consumer.start();

        var captor =
            ArgumentCaptor.forClass(ShutdownListener.class);

        verify(firstChannel).addShutdownListener(
            captor.capture()
        );

        captor.getValue().shutdownCompleted(
            mock(ShutdownSignalException.class)
        );

        consumer.maintain();

        assertEquals(
            NotificationConsumerState.RETRY_WAIT,
            consumer.getState()
        );
    }

    private void awaitCondition(
            BooleanSupplier condition)
            throws Exception {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(5);

        while (!condition.getAsBoolean()
                && System.nanoTime() - deadline < 0) {

            Thread.sleep(5);
        }

        assertTrue(
            condition.getAsBoolean(),
            "Expected condition was not reached"
        );
    }

    @Test
    void shouldBlockRegistrationAfterFailedCleanup()
            throws Exception {

        doAnswer(invocation -> {

            abortAttempts.incrementAndGet();

            throw new IOException(
                "Controlled cleanup failure"
            );

        }).when(firstChannel).abort();

        interruptChannel();

        awaitCondition(() -> abortAttempts.get() >= 1);

        assertFalse(
            consumer.isChannelCleanupComplete()
        );

        consumer.maintain();

        assertFalse(consumer.isRunning());

        verify(connection, times(1)).createChannel();
    }

    @Test
    void shouldRetryFailedChannelCleanup()
            throws Exception {

        doAnswer(invocation -> {

            abortAttempts.incrementAndGet();

            throw new IOException(
                "Controlled cleanup failure"
            );

        }).when(firstChannel).abort();

        interruptChannel();

        awaitCondition(() -> {

            consumer.maintain();

            return abortAttempts.get() >= 2;
        });

        assertTrue(consumer.getRetryAttempts() >= 2);

        assertFalse(consumer.isRunning());

        verify(connection, times(1)).createChannel();
    }

    @Test
    void shouldRecoverAfterSuccessfulCleanupRetry()
            throws Exception {

        doAnswer(invocation -> {

            int attempt =
                abortAttempts.incrementAndGet();

            if (attempt == 1) {

                throw new IOException(
                    "First cleanup attempt failed"
                );
            }

            firstChannelOpen.set(false);

            return null;

        }).when(firstChannel).abort();

        interruptChannel();

        awaitCondition(() -> {

            consumer.maintain();

            return consumer.isRunning();
        });

        assertEquals(2, abortAttempts.get());

        assertFalse(firstChannelOpen.get());

        assertEquals(
            NotificationConsumerState.RUNNING,
            consumer.getState()
        );

        verify(connection, times(2)).createChannel();
    }

    @Test
    void shouldNotRegisterWhileOldChannelRemainsOpen()
            throws Exception {

        doAnswer(invocation -> {

            abortAttempts.incrementAndGet();

            return null;

        }).when(firstChannel).abort();

        interruptChannel();

        awaitCondition(() -> abortAttempts.get() >= 1);

        assertTrue(firstChannelOpen.get());

        assertFalse(
            consumer.isChannelCleanupComplete()
        );

        awaitCondition(() -> {

            consumer.maintain();

            return abortAttempts.get() >= 2;
        });

        assertFalse(consumer.isRunning());

        verify(connection, times(1)).createChannel();
    }
}
package se.carebridge.notification.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.CancelCallback;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class NotificationChannelCleanupTest {

    private NotificationConsumer consumer;
    private Channel channel;
    private CancelCallback cancelCallback;

    private AtomicBoolean channelOpen;

    private CountDownLatch cleanupStarted;
    private CountDownLatch allowCleanup;
    private CountDownLatch cleanupFinished;

    @BeforeEach
    void setUp() throws Exception {

        var manager =
            mock(RabbitMqConnectionManager.class);

        var connection = mock(Connection.class);

        channel = mock(Channel.class);

        channelOpen = new AtomicBoolean(true);

        cleanupStarted = new CountDownLatch(1);
        allowCleanup = new CountDownLatch(1);
        cleanupFinished = new CountDownLatch(1);

        when(manager.getConnection())
            .thenReturn(connection);

        when(connection.createChannel())
            .thenReturn(channel);

        when(channel.isOpen())
            .thenAnswer(invocation -> channelOpen.get());

        when(channel.basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            any(CancelCallback.class)
        )).thenReturn("cleanup-test-consumer");

        doAnswer(invocation -> {

            cleanupStarted.countDown();

            if (!allowCleanup.await(
                    5, TimeUnit.SECONDS)) {

                throw new IllegalStateException(
                    "Cleanup test timed out"
                );
            }

            channelOpen.set(false);

            cleanupFinished.countDown();

            return null;

        }).when(channel).abort();

        consumer = new NotificationConsumer();

        consumer.connectionManager = manager;

        consumer.messageHandler =
            mock(NotificationMessageHandler.class);

        consumer.deliveryPolicy =
            new NotificationDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = "carebridge.notification";
        consumer.prefetch = 10;
    }

    @AfterEach
    void cleanup() {

        allowCleanup.countDown();

        consumer.stop();
    }

    private void startAndCancel() throws Exception {

        consumer.start();

        var captor =
            ArgumentCaptor.forClass(CancelCallback.class);

        verify(channel).basicConsume(
            eq("carebridge.notification"),
            eq(false),
            any(DeliverCallback.class),
            captor.capture()
        );

        cancelCallback = captor.getValue();

        cancelCallback.handle("cleanup-test-consumer");

        assertTrue(
            cleanupStarted.await(3, TimeUnit.SECONDS)
        );
    }

    private void awaitCleanupCompletion()
            throws Exception {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(3);

        while (!consumer.isChannelCleanupComplete()
                && System.nanoTime() - deadline < 0) {

            Thread.sleep(10);
        }

        assertTrue(consumer.isChannelCleanupComplete());
    }

    @Test
    void shouldInitiallyHaveNoPendingCleanup() {

        assertTrue(consumer.isChannelCleanupComplete());
    }

    @Test
    void shouldDetectPendingChannelCleanup()
            throws Exception {

        startAndCancel();

        assertFalse(
            consumer.isChannelCleanupComplete()
        );
    }

    @Test
    void shouldConfirmCompletedChannelCleanup()
            throws Exception {

        startAndCancel();

        allowCleanup.countDown();

        assertTrue(
            cleanupFinished.await(3, TimeUnit.SECONDS)
        );

        awaitCleanupCompletion();

        assertFalse(channelOpen.get());
    }

    @Test
    void shouldAllowRepeatedCleanupChecks()
            throws Exception {

        startAndCancel();

        allowCleanup.countDown();

        awaitCleanupCompletion();

        assertTrue(consumer.isChannelCleanupComplete());
        assertTrue(consumer.isChannelCleanupComplete());

        verify(channel, times(1)).abort();
    }

    @Test
    void shouldNotConfirmCleanupWhileChannelRemainsOpen()
            throws Exception {

        doAnswer(invocation -> {

            cleanupStarted.countDown();
            cleanupFinished.countDown();

            return null;

        }).when(channel).abort();

        startAndCancel();

        assertTrue(
            cleanupFinished.await(3, TimeUnit.SECONDS)
        );

        assertTrue(channelOpen.get());

        assertFalse(
            consumer.isChannelCleanupComplete()
        );

        channelOpen.set(false);

        awaitCleanupCompletion();
    }
}
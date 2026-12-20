package se.carebridge.audit.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuditConsumerRetrySafetyTest {

    private AuditConsumer consumer;
    private AuditRetryPolicy retryPolicy;
    private RabbitMqConnectionManager connectionManager;
    private Connection connection;
    private Channel channel;
    private AtomicBoolean channelOpen;

    @BeforeEach
    void setUp() throws Exception {

        connectionManager =
            mock(RabbitMqConnectionManager.class);

        connection = mock(Connection.class);
        channel = mock(Channel.class);

        channelOpen = new AtomicBoolean(true);

        when(connectionManager.getConnection())
            .thenReturn(connection);

        when(connection.createChannel())
            .thenReturn(channel);

        when(channel.isOpen())
            .thenAnswer(invocation -> channelOpen.get());

        when(channel.basicConsume(
            anyString(),
            eq(false),
            any(com.rabbitmq.client.DeliverCallback.class),
            any(com.rabbitmq.client.CancelCallback.class)
        )).thenReturn("audit-safety-test");

        doAnswer(invocation -> {
            channelOpen.set(false);
            return null;
        }).when(channel).abort();

        retryPolicy = new AuditRetryPolicy();

        retryPolicy.initialDelayMs = 10;
        retryPolicy.maxDelayMs = 100;
        retryPolicy.multiplier = 2.0;
        retryPolicy.jitter = 0.0;

        consumer = new AuditConsumer();

        consumer.connectionManager = connectionManager;
        consumer.messageHandler = mock(AuditMessageHandler.class);
        consumer.deliveryPolicy = new AuditDeliveryPolicy();
        consumer.retryPolicy = retryPolicy;

        consumer.enabled = true;
        consumer.queue = "audit.safety.test";
        consumer.prefetch = 10;
    }

    @AfterEach
    void tearDown() {

        if (consumer != null) {
            consumer.stop();
        }
    }

    @Test
    void shouldRejectInvalidInitialDelay() {

        retryPolicy.initialDelayMs = 0;

        assertInvalidConfiguration();
    }

    @Test
    void shouldRejectInvalidMaximumDelay() {

        retryPolicy.maxDelayMs = 5;

        assertInvalidConfiguration();
    }

    @Test
    void shouldRejectInvalidMultiplier() {

        retryPolicy.multiplier = 0.5;

        assertInvalidConfiguration();
    }

    @Test
    void shouldRejectInvalidJitter() {

        retryPolicy.jitter = 1.5;

        assertInvalidConfiguration();
    }

    @Test
    void shouldCleanChannelWhenRetrySchedulingFails()
            throws Exception {

        consumer.start();

        assertEquals(
            AuditConsumerState.RUNNING,
            consumer.getState()
        );

        retryPolicy.initialDelayMs = 0;

        channelOpen.set(false);

        consumer.maintain();

        assertEquals(
            AuditConsumerState.PERMANENT_FAILURE,
            consumer.getState()
        );

        assertTrue(consumer.isPaused());
        assertFalse(consumer.isRunning());

        verify(channel, timeout(5000)).abort();

        awaitCleanup();

        consumer.maintain();
        consumer.maintain();

        verify(connection, times(1)).createChannel();
    }

    @Test
    void shouldBlockRegistrationWhenCleanupRetrySchedulingFails()
            throws Exception {

        doThrow(new IOException("Controlled cleanup failure"))
            .doAnswer(invocation -> {
                channelOpen.set(false);
                return null;
            })
            .when(channel).abort();

        consumer.start();

        channelOpen.set(false);

        consumer.maintain();

        assertEquals(
            AuditConsumerState.RETRY_WAIT,
            consumer.getState()
        );

        verify(channel, timeout(5000)).abort();

        retryPolicy.initialDelayMs = 0;

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(5);

        while (
            consumer.getState()
                != AuditConsumerState.PERMANENT_FAILURE
            && System.nanoTime() < deadline
        ) {
            consumer.maintain();
            Thread.sleep(10);
        }

        assertEquals(
            AuditConsumerState.PERMANENT_FAILURE,
            consumer.getState()
        );

        assertTrue(consumer.isPaused());
        assertFalse(consumer.isRunning());

        verify(channel, timeout(5000).times(2)).abort();

        awaitCleanup();

        consumer.maintain();
        consumer.maintain();

        verify(connection, times(1)).createChannel();
    }

    private void assertInvalidConfiguration() {

        assertThrows(
            IllegalStateException.class,
            consumer::start
        );

        assertEquals(
            AuditConsumerState.STOPPED,
            consumer.getState()
        );

        assertFalse(consumer.isRunning());

        verifyNoInteractions(connectionManager);
    }

    private void awaitCleanup()
            throws InterruptedException {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(5);

        while (
            !consumer.isChannelCleanupComplete()
            && System.nanoTime() < deadline
        ) {
            Thread.sleep(10);
        }

        assertTrue(
            consumer.isChannelCleanupComplete(),
            "Channel cleanup did not complete"
        );
    }
}
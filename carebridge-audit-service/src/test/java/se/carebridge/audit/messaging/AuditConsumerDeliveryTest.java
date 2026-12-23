package se.carebridge.audit.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.CancelCallback;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.Envelope;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class AuditConsumerDeliveryTest {

    private AuditConsumer consumer;

    private AuditMessageHandler handler;

    private Channel channel;

    private DeliverCallback deliverCallback;

    private CancelCallback cancelCallback;

    private Delivery delivery;

    private AMQP.BasicProperties properties;

    private byte[] body;

    @BeforeEach
    void setUp() throws Exception {

        var manager =
            mock(RabbitMqConnectionManager.class);

        var connection = mock(Connection.class);

        channel = mock(Channel.class);

        handler = mock(AuditMessageHandler.class);

        when(manager.getConnection())
            .thenReturn(connection);

        when(connection.createChannel())
            .thenReturn(channel);

        when(channel.isOpen())
            .thenReturn(true);

        when(channel.basicConsume(
                anyString(),
                anyBoolean(),
                any(DeliverCallback.class),
                any(CancelCallback.class)))
            .thenReturn("audit-delivery-test");

        doAnswer(invocation -> {

            when(channel.isOpen())
                .thenReturn(false);

            return null;

        }).when(channel).abort();

        consumer = new AuditConsumer();

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy = new AuditDeliveryPolicy();
        consumer.retryPolicy = new AuditRetryPolicy();

        consumer.retryPolicy.jitter = 0.0;

        consumer.enabled = true;
        consumer.queue = "carebridge.audit";
        consumer.prefetch = 10;

        consumer.start();

        var deliveryCaptor =
            ArgumentCaptor.forClass(DeliverCallback.class);

        var cancellationCaptor =
            ArgumentCaptor.forClass(CancelCallback.class);

        verify(channel).basicConsume(
            eq("carebridge.audit"),
            eq(false),
            deliveryCaptor.capture(),
            cancellationCaptor.capture()
        );

        deliverCallback = deliveryCaptor.getValue();

        cancelCallback = cancellationCaptor.getValue();

        properties = new AMQP.BasicProperties.Builder()
            .messageId("synthetic-test-event")
            .type("AppointmentCreated")
            .contentType("application/json")
            .contentEncoding("UTF-8")
            .build();

        body = "{}".getBytes(StandardCharsets.UTF_8);

        delivery = new Delivery(
            new Envelope(
                42L,
                false,
                "carebridge.events",
                "appointment.created"
            ),
            properties,
            body
        );
    }

    @AfterEach
    void tearDown() {

        consumer.stop();
    }

    private void respondWith(
            AuditMessageHandler.Outcome outcome) {

        when(handler.handle(
            "appointment.created",
            properties,
            body
        )).thenReturn(outcome);
    }

    private void deliver() throws IOException {

        deliverCallback.handle(
            "audit-delivery-test",
            delivery
        );
    }

    private void verifyNoAcknowledgement()
            throws IOException {

        verify(channel, never())
            .basicAck(anyLong(), anyBoolean());

        verify(channel, never())
            .basicNack(
                anyLong(),
                anyBoolean(),
                anyBoolean()
            );

        verify(channel, never())
            .basicReject(anyLong(), anyBoolean());
    }

    @Test
    void shouldAcknowledgeCreatedEventAfterProcessing()
            throws Exception {

        respondWith(AuditMessageHandler.Outcome.CREATED);

        deliver();

        var order = inOrder(handler, channel);

        order.verify(handler).handle(
            "appointment.created",
            properties,
            body
        );

        order.verify(channel).basicAck(42L, false);

        assertTrue(consumer.isRunning());

        assertEquals(0, consumer.getRetryAttempts());

        System.out.println(
            "CREATED acknowledgement order: VERIFIED"
        );
    }

    @Test
    void shouldAcknowledgeDuplicateAfterProcessing()
            throws Exception {

        respondWith(AuditMessageHandler.Outcome.DUPLICATE);

        deliver();

        var order = inOrder(handler, channel);

        order.verify(handler).handle(
            "appointment.created",
            properties,
            body
        );

        order.verify(channel).basicAck(42L, false);

        assertTrue(consumer.isRunning());

        assertEquals(0, consumer.getRetryAttempts());

        System.out.println(
            "DUPLICATE acknowledgement order: VERIFIED"
        );
    }

    @Test
    void shouldRejectPermanentFailureAndContinue()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(
            AuditMessageHandler.Outcome.PERMANENT_FAILURE,
            AuditMessageHandler.Outcome.CREATED
        );

        deliver();

        verify(channel).basicReject(42L, false);
        verify(channel, never()).basicAck(anyLong(), anyBoolean());

        assertTrue(consumer.isRunning());
        assertFalse(consumer.isPaused());
        assertEquals(0, consumer.getRetryAttempts());

        deliver();

        verify(channel).basicAck(42L, false);
        verify(channel, never()).abort();

        assertTrue(consumer.isRunning());
    }

    @Test
    void shouldScheduleRetryWithoutAcknowledgement()
            throws Exception {

        respondWith(
            AuditMessageHandler.Outcome.RETRY_REQUIRED
        );

        deliver();

        verifyNoAcknowledgement();

        assertTrue(consumer.isPaused());

        assertEquals(
            AuditConsumerState.RETRY_WAIT,
            consumer.getState()
        );

        assertEquals(1, consumer.getRetryAttempts());

        verify(channel, timeout(5000)).abort();

        System.out.println(
            "Transient failure retry scheduling: VERIFIED"
        );
    }

    @Test
    void shouldPauseAfterUnexpectedHandlerFailure()
            throws Exception {

        when(handler.handle(
            "appointment.created",
            properties,
            body
        )).thenThrow(
            new IllegalStateException(
                "Controlled handler failure"
            )
        );

        deliver();

        verifyNoAcknowledgement();

        assertTrue(consumer.isPaused());

        assertEquals(
            AuditConsumerState.RETRY_WAIT,
            consumer.getState()
        );

        assertEquals(1, consumer.getRetryAttempts());

        verify(channel, timeout(5000)).abort();
    }

    @Test
    void shouldScheduleRetryAfterAcknowledgementFailure()
            throws Exception {

        respondWith(AuditMessageHandler.Outcome.CREATED);

        doThrow(new IOException(
            "Controlled ACK failure"
        )).when(channel).basicAck(42L, false);

        deliver();

        verify(channel).basicAck(42L, false);

        assertTrue(consumer.isPaused());

        assertEquals(
            AuditConsumerState.RETRY_WAIT,
            consumer.getState()
        );

        assertEquals(1, consumer.getRetryAttempts());

        verify(channel, timeout(5000)).abort();

        System.out.println(
            "ACK failure recovery state: VERIFIED"
        );
    }

    @Test
    void shouldIgnoreFurtherDeliveriesWhilePaused()
            throws Exception {

        respondWith(
            AuditMessageHandler.Outcome.RETRY_REQUIRED
        );

        deliver();

        deliver();

        verify(handler, times(1)).handle(
            "appointment.created",
            properties,
            body
        );

        verifyNoAcknowledgement();

        assertTrue(consumer.isPaused());

        assertEquals(1, consumer.getRetryAttempts());
    }

    @Test
    void shouldPauseWhenBrokerCancelsConsumer()
            throws Exception {

        cancelCallback.handle("audit-delivery-test");

        assertTrue(consumer.isPaused());

        assertFalse(consumer.isRunning());

        assertEquals(
            AuditConsumerState.RETRY_WAIT,
            consumer.getState()
        );

        assertEquals(1, consumer.getRetryAttempts());

        verifyNoInteractions(handler);

        verifyNoAcknowledgement();

        verify(channel, timeout(5000)).abort();

        System.out.println(
            "Broker cancellation handling: VERIFIED"
        );
    }

    @Test
    void shouldCleanUpChannelOutsideDeliveryThread()
            throws Exception {

        Thread deliveryThread = Thread.currentThread();

        AtomicReference<Thread> cleanupThread =
            new AtomicReference<>();

        CountDownLatch cleanupStarted =
            new CountDownLatch(1);

        doAnswer(invocation -> {

            cleanupThread.set(Thread.currentThread());

            when(channel.isOpen()).thenReturn(false);

            cleanupStarted.countDown();

            return null;

        }).when(channel).abort();

        respondWith(
            AuditMessageHandler.Outcome.RETRY_REQUIRED
        );

        deliver();

        assertTrue(
            cleanupStarted.await(5, TimeUnit.SECONDS)
        );

        assertNotNull(cleanupThread.get());

        assertNotSame(
            deliveryThread,
            cleanupThread.get()
        );

        assertEquals(
            "audit-channel-cleanup",
            cleanupThread.get().getName()
        );

        System.out.println(
            "Asynchronous channel cleanup: VERIFIED"
        );
    }

    @Test
    void shouldWaitForChannelCleanupDuringShutdown()
            throws Exception {

        CountDownLatch cleanupStarted =
            new CountDownLatch(1);

        CountDownLatch releaseCleanup =
            new CountDownLatch(1);

        CountDownLatch cleanupFinished =
            new CountDownLatch(1);

        CountDownLatch shutdownFinished =
            new CountDownLatch(1);

        doAnswer(invocation -> {

            cleanupStarted.countDown();

            if (!releaseCleanup.await(
                    5, TimeUnit.SECONDS)) {

                throw new IOException(
                    "Cleanup release timed out"
                );
            }

            when(channel.isOpen()).thenReturn(false);

            cleanupFinished.countDown();

            return null;

        }).when(channel).abort();

        respondWith(
            AuditMessageHandler.Outcome.RETRY_REQUIRED
        );

        Thread shutdownThread = new Thread(() -> {

            try {

                consumer.stop();

            } finally {

                shutdownFinished.countDown();
            }

        }, "audit-test-shutdown");

        shutdownThread.setDaemon(true);

        try {

            deliver();

            assertTrue(
                cleanupStarted.await(5, TimeUnit.SECONDS)
            );

            shutdownThread.start();

            assertFalse(
                shutdownFinished.await(
                    100, TimeUnit.MILLISECONDS
                )
            );

            releaseCleanup.countDown();

            assertTrue(
                cleanupFinished.await(5, TimeUnit.SECONDS)
            );

            assertTrue(
                shutdownFinished.await(5, TimeUnit.SECONDS)
            );

            assertEquals(
                AuditConsumerState.SHUTDOWN,
                consumer.getState()
            );

            assertFalse(consumer.isRunning());

            System.out.println(
                "Shutdown waits for channel cleanup: VERIFIED"
            );

        } finally {

            releaseCleanup.countDown();

            shutdownThread.join(5000);
        }
    }

    @Test
    void shouldIgnoreDeliveryAfterShutdown()
            throws Exception {

        consumer.stop();

        deliver();

        verifyNoInteractions(handler);

        verifyNoAcknowledgement();

        assertEquals(
            AuditConsumerState.SHUTDOWN,
            consumer.getState()
        );

        assertFalse(consumer.isRunning());

        System.out.println(
            "Delivery after shutdown protection: VERIFIED"
        );
    }
}

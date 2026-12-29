package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Delivery;
import com.rabbitmq.client.Envelope;
import com.rabbitmq.client.DeliverCallback;
import com.rabbitmq.client.CancelCallback;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static se.carebridge.notification.messaging.NotificationMessageHandler.Outcome.*;

class NotificationConsumerDeliveryTest {

    private NotificationConsumer consumer;
    private NotificationMessageHandler handler;
    private RabbitMqConnectionManager connectionManager;
    private Connection connection;
    private Channel channel;

    private DeliverCallback deliverCallback;
    private CancelCallback cancelCallback;

    private Delivery delivery;
    private AMQP.BasicProperties properties;
    private byte[] body;

    @BeforeEach
    void setup() throws Exception {

        connectionManager =
            mock(RabbitMqConnectionManager.class);

        connection = mock(Connection.class);
        channel = mock(Channel.class);

        handler = mock(NotificationMessageHandler.class);

        consumer = new NotificationConsumer();

        consumer.connectionManager = connectionManager;
        consumer.messageHandler = handler;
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

        properties = new AMQP.BasicProperties.Builder()
            .type("AppointmentCreated")
            .contentType("application/json")
            .contentEncoding("UTF-8")
            .deliveryMode(2)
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

        deliverCallback = deliveryCaptor.getValue();
        cancelCallback = cancelCaptor.getValue();
    }

    @AfterEach
    void cleanup() {
        consumer.stop();
    }

    private void deliver() throws IOException {

        deliverCallback.handle(
            "notification-test-consumer",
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
    void shouldAcknowledgeCreatedEvent()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(CREATED);

        deliver();

        verify(channel).basicAck(42L, false);

        assertTrue(consumer.isRunning());
        assertFalse(consumer.isPaused());
    }

    @Test
    void shouldAcknowledgeDuplicateEvent()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(DUPLICATE);

        deliver();

        verify(channel).basicAck(42L, false);

        assertTrue(consumer.isRunning());
    }

    @Test
    void shouldProcessBeforeAcknowledgement()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(CREATED);

        deliver();

        var order = inOrder(handler, channel);

        order.verify(handler).handle(
            "appointment.created", properties, body
        );

        order.verify(channel).basicAck(42L, false);
    }

    @Test
    void shouldRejectPermanentFailureAndContinue()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(
            NotificationMessageHandler.Outcome.PERMANENT_FAILURE,
            NotificationMessageHandler.Outcome.CREATED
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
    void shouldPauseWhenRetryIsRequired()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(RETRY_REQUIRED);

        deliver();

        verifyNoAcknowledgement();

        verify(channel, timeout(5000).times(1)).abort();

        assertTrue(consumer.isPaused());
        assertFalse(consumer.isRunning());
    }

    @Test
    void shouldPauseAfterUnexpectedFailure()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenThrow(
            new IllegalStateException(
                "Simulated processing failure"
            )
        );

        deliver();

        verifyNoAcknowledgement();

        verify(channel, timeout(5000).times(1)).abort();

        assertTrue(consumer.isPaused());
        assertFalse(consumer.isRunning());
    }

    @Test
    void shouldPauseAfterAcknowledgementFailure()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(CREATED);

        doThrow(new IOException("Simulated ACK failure"))
            .when(channel).basicAck(42L, false);

        deliver();

        verify(channel).basicAck(42L, false);

        verify(channel, timeout(5000).times(1)).abort();

        assertTrue(consumer.isPaused());
        assertFalse(consumer.isRunning());
    }

    @Test
    void shouldIgnoreFurtherDeliveriesWhenPaused()
            throws Exception {

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(RETRY_REQUIRED);

        deliver();
        deliver();

        verify(handler, times(1)).handle(
            "appointment.created", properties, body
        );

        verifyNoAcknowledgement();

        consumer.start();

        verify(connection, times(1)).createChannel();

        assertTrue(consumer.isPaused());
    }

    @Test
    void shouldPauseWhenCancelledByBroker()
            throws Exception {

        cancelCallback.handle(
            "notification-test-consumer"
        );

        verify(channel, timeout(5000).times(1)).abort();

        verifyNoInteractions(handler);

        assertTrue(consumer.isPaused());
        assertFalse(consumer.isRunning());
    }

    @Test
    @org.junit.jupiter.api.Timeout(15)
    void shouldCloseChannelOutsideCallbackThread()
            throws Exception {

        var abortStarted =
            new java.util.concurrent.CountDownLatch(1);

        var allowAbort =
            new java.util.concurrent.CountDownLatch(1);

        var abortFinished =
            new java.util.concurrent.CountDownLatch(1);

        var cleanupThread =
            new java.util.concurrent.atomic.AtomicReference<Thread>();

        Thread callbackThread = Thread.currentThread();

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(RETRY_REQUIRED);

        doAnswer(invocation -> {

            cleanupThread.set(Thread.currentThread());
            abortStarted.countDown();

            try {
                assertTrue(
                    allowAbort.await(
                        5,
                        java.util.concurrent.TimeUnit.SECONDS
                    )
                );
            } finally {
                abortFinished.countDown();
            }

            return null;

        }).when(channel).abort();

        try {

            deliver();

            assertTrue(
                abortStarted.await(
                    3,
                    java.util.concurrent.TimeUnit.SECONDS
                )
            );

            assertNotSame(
                callbackThread,
                cleanupThread.get()
            );

            assertTrue(consumer.isPaused());
            assertFalse(consumer.isRunning());

            assertEquals(1L, abortFinished.getCount());

            verifyNoAcknowledgement();

        } finally {
            allowAbort.countDown();
        }

        assertTrue(
            abortFinished.await(
                3,
                java.util.concurrent.TimeUnit.SECONDS
            )
        );

        verify(channel, times(1)).abort();

        System.out.println(
            "Callback completed independently of channel cleanup"
        );
    }


    @Test
    @org.junit.jupiter.api.Timeout(15)
    void shouldWaitForChannelCleanupDuringShutdown()
            throws Exception {

        var abortStarted =
            new java.util.concurrent.CountDownLatch(1);

        var allowAbort =
            new java.util.concurrent.CountDownLatch(1);

        var abortFinished =
            new java.util.concurrent.CountDownLatch(1);

        var executor =
            java.util.concurrent.Executors.newSingleThreadExecutor();

        var stopStarted =
            new java.util.concurrent.CountDownLatch(1);

        when(handler.handle(
            "appointment.created", properties, body
        )).thenReturn(RETRY_REQUIRED);

        doAnswer(invocation -> {

            abortStarted.countDown();

            try {
                allowAbort.await();
            } finally {
                abortFinished.countDown();
            }

            return null;

        }).when(channel).abort();

        try {

            deliver();

            assertTrue(abortStarted.await(
                3, java.util.concurrent.TimeUnit.SECONDS
            ));

            var shutdown = executor.submit(() -> {
                stopStarted.countDown();
                consumer.stop();
            });

            assertTrue(stopStarted.await(
                3, java.util.concurrent.TimeUnit.SECONDS
            ));

            assertThrows(
                java.util.concurrent.TimeoutException.class,
                () -> shutdown.get(
                    250,
                    java.util.concurrent.TimeUnit.MILLISECONDS
                )
            );

            allowAbort.countDown();

            shutdown.get(
                3, java.util.concurrent.TimeUnit.SECONDS
            );

            assertEquals(0L, abortFinished.getCount());

            assertFalse(consumer.isRunning());

            verify(channel, times(1)).abort();

            verifyNoAcknowledgement();

            System.out.println(
                "Shutdown waited for channel cleanup successfully"
            );

        } finally {

            allowAbort.countDown();
            executor.shutdownNow();
        }
    }

}

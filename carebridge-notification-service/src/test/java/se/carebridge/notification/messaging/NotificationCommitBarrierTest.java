package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static se.carebridge.notification.messaging.NotificationMessageHandler.Outcome.*;

@Timeout(20)
class NotificationCommitBarrierTest {

    private static final String ROUTING_KEY =
        "appointment.created";

    private final AMQP.BasicProperties properties =
        new AMQP.BasicProperties.Builder().build();

    private final byte[] body = new byte[] {1, 2, 3};

    @Test
    void shouldBlockFirstSuccessfulDeliveryUntilReleased()
            throws Exception {

        var delegate = mock(NotificationMessageHandler.class);

        when(delegate.handle(ROUTING_KEY, properties, body))
            .thenReturn(CREATED);

        var barrier = new NotificationCommitBarrier(delegate);
        var executor = Executors.newSingleThreadExecutor();

        try {

            var result = executor.submit(() ->
                barrier.handle(ROUTING_KEY, properties, body)
            );

            assertTrue(
                barrier.awaitFirstCommit(Duration.ofSeconds(5))
            );

            assertEquals(CREATED, barrier.getFirstOutcome());
            assertEquals(1, barrier.getDeliveryCount());
            assertFalse(result.isDone());

            barrier.release();

            assertEquals(
                CREATED,
                result.get(5, TimeUnit.SECONDS)
            );

        } finally {

            barrier.release();
            executor.shutdownNow();
        }
    }

    @Test
    void shouldContinueAfterBarrierRelease() {

        var delegate = mock(NotificationMessageHandler.class);

        when(delegate.handle(ROUTING_KEY, properties, body))
            .thenReturn(CREATED);

        var barrier = new NotificationCommitBarrier(delegate);

        barrier.release();

        assertEquals(
            CREATED,
            barrier.handle(ROUTING_KEY, properties, body)
        );

        assertEquals(1, barrier.getDeliveryCount());

        verify(delegate).handle(
            ROUTING_KEY, properties, body
        );
    }

    @Test
    void shouldRecordDuplicateDelivery() throws Exception {

        var delegate = mock(NotificationMessageHandler.class);

        when(delegate.handle(ROUTING_KEY, properties, body))
            .thenReturn(CREATED, DUPLICATE);

        var barrier = new NotificationCommitBarrier(delegate);

        barrier.release();

        assertEquals(
            CREATED,
            barrier.handle(ROUTING_KEY, properties, body)
        );

        assertEquals(
            DUPLICATE,
            barrier.handle(ROUTING_KEY, properties, body)
        );

        assertTrue(
            barrier.awaitDuplicate(Duration.ofSeconds(1))
        );

        assertEquals(CREATED, barrier.getFirstOutcome());
        assertEquals(DUPLICATE, barrier.getSecondOutcome());
        assertEquals(2, barrier.getDeliveryCount());

        verify(delegate, times(2)).handle(
            ROUTING_KEY, properties, body
        );
    }

    @Test
    void shouldNotBlockFailedFirstDelivery() throws Exception {

        var delegate = mock(NotificationMessageHandler.class);

        when(delegate.handle(ROUTING_KEY, properties, body))
            .thenReturn(RETRY_REQUIRED);

        var barrier = new NotificationCommitBarrier(delegate);
        var executor = Executors.newSingleThreadExecutor();

        try {

            var result = executor.submit(() ->
                barrier.handle(ROUTING_KEY, properties, body)
            );

            assertEquals(
                RETRY_REQUIRED,
                result.get(5, TimeUnit.SECONDS)
            );

            assertEquals(
                RETRY_REQUIRED,
                barrier.getFirstOutcome()
            );

            assertEquals(1, barrier.getDeliveryCount());

        } finally {

            barrier.release();
            executor.shutdownNow();
        }
    }

    @Test
    void shouldPreserveInterruptedStatus() throws Exception {

        var delegate = mock(NotificationMessageHandler.class);

        when(delegate.handle(ROUTING_KEY, properties, body))
            .thenReturn(CREATED);

        var barrier = new NotificationCommitBarrier(delegate);

        var failure = new AtomicReference<Throwable>();
        var interrupted = new AtomicBoolean(false);
        var completed = new CountDownLatch(1);

        Thread worker = new Thread(() -> {

            try {

                barrier.handle(
                    ROUTING_KEY, properties, body
                );

            } catch (Throwable exception) {

                failure.set(exception);

                interrupted.set(
                    Thread.currentThread().isInterrupted()
                );

            } finally {

                completed.countDown();
            }
        });

        worker.setDaemon(true);
        worker.start();

        try {

            assertTrue(
                barrier.awaitFirstCommit(Duration.ofSeconds(5))
            );

            worker.interrupt();

            assertTrue(
                completed.await(5, TimeUnit.SECONDS)
            );

            assertInstanceOf(
                IllegalStateException.class,
                failure.get()
            );

            assertInstanceOf(
                InterruptedException.class,
                failure.get().getCause()
            );

            assertTrue(interrupted.get());

        } finally {

            barrier.release();
            worker.interrupt();
            worker.join(5000);
        }
    }
}
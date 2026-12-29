package se.carebridge.audit.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class AuditRetryTrackerTest {

    private AuditRetryPolicy policy;

    private AuditRetryTracker tracker;

    private AtomicLong clock;

    @BeforeEach
    void setUp() {

        policy = new AuditRetryPolicy();

        policy.initialDelayMs = 5000;
        policy.maxDelayMs = 300000;
        policy.multiplier = 2.0;
        policy.jitter = 0.0;

        clock = new AtomicLong(0L);

        tracker = new AuditRetryTracker(
            policy,
            clock::get
        );
    }

    @Test
    void shouldStartWithoutRetryAttempts() {

        assertEquals(0, tracker.getRetryAttempts());

        assertTrue(tracker.isRetryDue());
    }

    @Test
    void shouldScheduleFirstRetry() {

        assertEquals(
            5000L,
            tracker.scheduleRetry()
        );

        assertEquals(1, tracker.getRetryAttempts());

        assertFalse(tracker.isRetryDue());
    }

    @Test
    void shouldIncreaseDelayForRepeatedRetries() {

        assertEquals(5000L, tracker.scheduleRetry());
        assertEquals(10000L, tracker.scheduleRetry());
        assertEquals(20000L, tracker.scheduleRetry());
        assertEquals(40000L, tracker.scheduleRetry());

        assertEquals(4, tracker.getRetryAttempts());

        System.out.println(
            "Retry attempt progression: VERIFIED"
        );
    }

    @Test
    void shouldNotAllowRetryBeforeDeadline() {

        tracker.scheduleRetry();

        clock.set(
            TimeUnit.MILLISECONDS.toNanos(4999L)
        );

        assertFalse(tracker.isRetryDue());
    }

    @Test
    void shouldAllowRetryAtAndAfterDeadline() {

        tracker.scheduleRetry();

        clock.set(
            TimeUnit.MILLISECONDS.toNanos(5000L)
        );

        assertTrue(tracker.isRetryDue());

        clock.set(
            TimeUnit.MILLISECONDS.toNanos(6000L)
        );

        assertTrue(tracker.isRetryDue());

        System.out.println(
            "Retry deadline handling: VERIFIED"
        );
    }

    @Test
    void shouldResetRetryState() {

        tracker.scheduleRetry();
        tracker.scheduleRetry();
        tracker.scheduleRetry();

        assertEquals(3, tracker.getRetryAttempts());

        tracker.reset();

        assertEquals(0, tracker.getRetryAttempts());

        assertTrue(tracker.isRetryDue());

        assertEquals(
            5000L,
            tracker.scheduleRetry()
        );

        assertEquals(1, tracker.getRetryAttempts());

        assertFalse(tracker.isRetryDue());

        System.out.println(
            "Retry state reset: VERIFIED"
        );
    }

    @Test
    void shouldRespectMaximumRetryDelay() {

        long delay = 0L;

        for (int i = 0; i < 100; i++) {

            delay = tracker.scheduleRetry();

            assertTrue(delay <= 300000L);
        }

        assertEquals(300000L, delay);

        assertEquals(100, tracker.getRetryAttempts());

        clock.set(
            TimeUnit.MILLISECONDS.toNanos(299999L)
        );

        assertFalse(tracker.isRetryDue());

        clock.set(
            TimeUnit.MILLISECONDS.toNanos(300000L)
        );

        assertTrue(tracker.isRetryDue());

        System.out.println(
            "Maximum retry delay tracking: VERIFIED"
        );
    }

    @Test
    void shouldTrackConcurrentRetryAttempts()
            throws Exception {

        int workers = 5;

        int attemptsPerWorker = 100;

        ExecutorService executor =
            Executors.newFixedThreadPool(workers);

        CountDownLatch ready =
            new CountDownLatch(workers);

        CountDownLatch start =
            new CountDownLatch(1);

        List<Future<?>> futures =
            new ArrayList<>();

        try {

            for (int i = 0; i < workers; i++) {

                futures.add(executor.submit(() -> {

                    ready.countDown();

                    if (!start.await(
                            10, TimeUnit.SECONDS)) {

                        throw new IllegalStateException(
                            "Concurrent start timed out"
                        );
                    }

                    for (int j = 0;
                            j < attemptsPerWorker;
                            j++) {

                        tracker.scheduleRetry();
                    }

                    return null;
                }));
            }

            assertTrue(
                ready.await(10, TimeUnit.SECONDS)
            );

            start.countDown();

            for (Future<?> future : futures) {

                future.get(10, TimeUnit.SECONDS);
            }

            assertEquals(
                workers * attemptsPerWorker,
                tracker.getRetryAttempts()
            );

            assertFalse(tracker.isRetryDue());

            System.out.println(
                "Concurrent retry attempts: VERIFIED (500/500)"
            );

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                executor.awaitTermination(
                    10, TimeUnit.SECONDS
                )
            );
        }
    }
}

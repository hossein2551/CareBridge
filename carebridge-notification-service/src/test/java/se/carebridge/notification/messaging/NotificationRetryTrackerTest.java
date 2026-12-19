package se.carebridge.notification.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class NotificationRetryTrackerTest {

    private NotificationRetryTracker tracker;
    private AtomicLong clock;

    @BeforeEach
    void setUp() {

        NotificationRetryPolicy policy =
            new NotificationRetryPolicy();

        policy.initialDelayMs = 5000;
        policy.maxDelayMs = 300000;
        policy.multiplier = 2.0;
        policy.jitter = 0.0;

        clock = new AtomicLong(0);

        tracker = new NotificationRetryTracker(
            policy,
            clock::get
        );
    }

    private void advanceTime(long milliseconds) {

        clock.addAndGet(
            TimeUnit.MILLISECONDS.toNanos(milliseconds)
        );
    }

    @Test
    void shouldInitiallyAllowRegistration() {

        assertTrue(tracker.isRetryDue());
        assertEquals(0, tracker.getRetryAttempts());
    }

    @Test
    void shouldScheduleInitialRetry() {

        assertEquals(5000L, tracker.scheduleRetry());

        assertEquals(1, tracker.getRetryAttempts());
        assertFalse(tracker.isRetryDue());
    }

    @Test
    void shouldPreventPrematureRetry() {

        tracker.scheduleRetry();

        advanceTime(4999);

        assertFalse(tracker.isRetryDue());
    }

    @Test
    void shouldAllowRetryAtExactDeadline() {

        tracker.scheduleRetry();

        advanceTime(5000);

        assertTrue(tracker.isRetryDue());
    }

    @Test
    void shouldIncreaseDelayAfterRepeatedFailures() {

        assertEquals(5000L, tracker.scheduleRetry());

        advanceTime(5000);

        assertEquals(10000L, tracker.scheduleRetry());

        advanceTime(10000);

        assertEquals(20000L, tracker.scheduleRetry());

        assertEquals(3, tracker.getRetryAttempts());
    }

    @Test
    void shouldRespectMaximumRetryDelay() {

        long delay = 0;

        for (int i = 0; i < 100; i++) {

            delay = tracker.scheduleRetry();

            assertTrue(delay <= 300000L);

            advanceTime(delay);
        }

        assertEquals(300000L, delay);
        assertEquals(100, tracker.getRetryAttempts());
    }

    @Test
    void shouldResetRetryState() {

        tracker.scheduleRetry();

        advanceTime(5000);

        tracker.scheduleRetry();

        tracker.reset();

        assertEquals(0, tracker.getRetryAttempts());
        assertTrue(tracker.isRetryDue());

        assertEquals(5000L, tracker.scheduleRetry());
        assertEquals(1, tracker.getRetryAttempts());
    }

    @Test
    void shouldHandleNanoTimeOverflow() {

        clock.set(
            Long.MAX_VALUE -
            TimeUnit.SECONDS.toNanos(2)
        );

        tracker.scheduleRetry();

        advanceTime(4999);

        assertFalse(tracker.isRetryDue());

        advanceTime(1);

        assertTrue(tracker.isRetryDue());
    }
}
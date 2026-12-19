package se.carebridge.notification.messaging;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class NotificationRetryTracker {

    private final NotificationRetryPolicy retryPolicy;
    private final LongSupplier nanoTime;

    private int retryAttempts;
    private long retryStartedAt;
    private long retryDelayNanos;

    NotificationRetryTracker(
            NotificationRetryPolicy retryPolicy) {

        this(retryPolicy, System::nanoTime);
    }

    NotificationRetryTracker(
            NotificationRetryPolicy retryPolicy,
            LongSupplier nanoTime) {

        this.retryPolicy =
            Objects.requireNonNull(retryPolicy);

        this.nanoTime =
            Objects.requireNonNull(nanoTime);
    }

    synchronized long scheduleRetry() {

        int nextAttempt =
            retryAttempts == Integer.MAX_VALUE
                ? Integer.MAX_VALUE
                : retryAttempts + 1;

        long delayMs =
            retryPolicy.calculateDelayMs(nextAttempt);

        retryDelayNanos =
            TimeUnit.MILLISECONDS.toNanos(delayMs);

        retryStartedAt = nanoTime.getAsLong();

        retryAttempts = nextAttempt;

        return delayMs;
    }

    synchronized boolean isRetryDue() {

        if (retryAttempts == 0) {
            return true;
        }

        long elapsed =
            nanoTime.getAsLong() - retryStartedAt;

        return elapsed >= retryDelayNanos;
    }

    synchronized int getRetryAttempts() {
        return retryAttempts;
    }

    synchronized void reset() {

        retryAttempts = 0;
        retryStartedAt = 0;
        retryDelayNanos = 0;
    }
}
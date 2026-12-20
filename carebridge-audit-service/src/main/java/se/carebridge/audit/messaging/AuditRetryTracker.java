package se.carebridge.audit.messaging;

import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

final class AuditRetryTracker {

    private final AuditRetryPolicy retryPolicy;

    private final LongSupplier nanoTime;

    private int retryAttempts;

    private long retryStartedAt;

    private long retryDelayNanos;

    AuditRetryTracker(AuditRetryPolicy retryPolicy) {

        this(retryPolicy, System::nanoTime);
    }

    AuditRetryTracker(
            AuditRetryPolicy retryPolicy,
            LongSupplier nanoTime) {

        this.retryPolicy = Objects.requireNonNull(
            retryPolicy,
            "Retry policy is required"
        );

        this.nanoTime = Objects.requireNonNull(
            nanoTime,
            "Time supplier is required"
        );
    }

    synchronized long scheduleRetry() {

        int nextAttempt =
            retryAttempts == Integer.MAX_VALUE
                ? Integer.MAX_VALUE
                : retryAttempts + 1;

        long delayMs =
            retryPolicy.calculateDelayMs(nextAttempt);

        long delayNanos =
            TimeUnit.MILLISECONDS.toNanos(delayMs);

        long startedAt =
            nanoTime.getAsLong();

        retryAttempts = nextAttempt;

        retryDelayNanos = delayNanos;

        retryStartedAt = startedAt;

        return delayMs;
    }

    synchronized boolean isRetryDue() {

        if (retryAttempts == 0) {

            return true;
        }

        long elapsedNanos =
            nanoTime.getAsLong() - retryStartedAt;

        return elapsedNanos >= retryDelayNanos;
    }

    synchronized int getRetryAttempts() {

        return retryAttempts;
    }

    synchronized void reset() {

        retryAttempts = 0;

        retryStartedAt = 0L;

        retryDelayNanos = 0L;
    }
}

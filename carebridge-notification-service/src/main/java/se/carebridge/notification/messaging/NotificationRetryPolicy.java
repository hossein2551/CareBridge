package se.carebridge.notification.messaging;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.concurrent.ThreadLocalRandom;

@ApplicationScoped
public class NotificationRetryPolicy {

    @ConfigProperty(
        name = "carebridge.notification.retry.initial-delay-ms",
        defaultValue = "5000"
    )
    long initialDelayMs = 5000;

    @ConfigProperty(
        name = "carebridge.notification.retry.max-delay-ms",
        defaultValue = "300000"
    )
    long maxDelayMs = 300000;

    @ConfigProperty(
        name = "carebridge.notification.retry.multiplier",
        defaultValue = "2.0"
    )
    double multiplier = 2.0;

    @ConfigProperty(
        name = "carebridge.notification.retry.jitter",
        defaultValue = "0.2"
    )
    double jitter = 0.2;

    public long calculateDelayMs(int attempt) {

        validateConfiguration();

        if (attempt < 1) {
            throw new IllegalArgumentException(
                "Retry attempt must be positive"
            );
        }

        double exponentialDelay =
            initialDelayMs *
            Math.pow(multiplier, attempt - 1);

        double cappedDelay =
            Math.min(exponentialDelay, maxDelayMs);

        double jitterFactor = jitter == 0.0
            ? 1.0
            : ThreadLocalRandom.current()
                .nextDouble(1.0 - jitter, 1.0 + jitter);

        long delay = Math.round(
            cappedDelay * jitterFactor
        );

        return Math.max(
            1L,
            Math.min(delay, maxDelayMs)
        );
    }

    private void validateConfiguration() {

        if (initialDelayMs < 1) {
            throw new IllegalStateException(
                "Initial retry delay must be positive"
            );
        }

        if (maxDelayMs < initialDelayMs) {
            throw new IllegalStateException(
                "Maximum delay must not be below initial delay"
            );
        }

        if (!Double.isFinite(multiplier)
                || multiplier < 1.0) {

            throw new IllegalStateException(
                "Retry multiplier must be finite and at least 1"
            );
        }

        if (!Double.isFinite(jitter)
                || jitter < 0.0
                || jitter >= 1.0) {

            throw new IllegalStateException(
                "Retry jitter must be between 0 and 1"
            );
        }
    }
}
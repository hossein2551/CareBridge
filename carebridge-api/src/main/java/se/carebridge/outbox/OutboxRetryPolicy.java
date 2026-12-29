package se.carebridge.outbox;

import java.time.Duration;
import java.util.concurrent.ThreadLocalRandom;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import jakarta.annotation.PostConstruct;
import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class OutboxRetryPolicy {

    @ConfigProperty(
        name = "carebridge.outbox.retry.initial-delay-ms"
    )
    long initialDelayMs;

    @ConfigProperty(
        name = "carebridge.outbox.retry.max-delay-ms"
    )
    long maxDelayMs;

    @ConfigProperty(
        name = "carebridge.outbox.retry.multiplier"
    )
    double multiplier;

    @ConfigProperty(
        name = "carebridge.outbox.retry.jitter"
    )
    double jitter;

    @PostConstruct
    void validateConfiguration() {

        if (initialDelayMs <= 0) {
            throw new IllegalArgumentException(
                "Initial retry delay must be positive"
            );
        }

        if (maxDelayMs < initialDelayMs) {
            throw new IllegalArgumentException(
                "Maximum retry delay must not be smaller than initial delay"
            );
        }

        if (!Double.isFinite(multiplier)
                || multiplier < 1.0) {
            throw new IllegalArgumentException(
                "Retry multiplier must be finite and at least 1.0"
            );
        }

        if (!Double.isFinite(jitter)
                || jitter < 0.0
                || jitter >= 1.0) {
            throw new IllegalArgumentException(
                "Retry jitter must be between 0.0 and 1.0 (exclusive)"
            );
        }
    }

    public Duration calculateDelay(int retryCount) {

        return calculateDelay(
            retryCount,
            ThreadLocalRandom.current().nextDouble()
        );
    }

    Duration calculateDelay(
            int retryCount,
            double randomValue) {

        if (retryCount < 1) {
            throw new IllegalArgumentException(
                "Retry count must be at least one"
            );
        }

        if (!Double.isFinite(randomValue)
                || randomValue < 0.0
                || randomValue > 1.0) {
            throw new IllegalArgumentException(
                "Random value must be between zero and one"
            );
        }

        double exponentialDelay =
            initialDelayMs
                * Math.pow(multiplier, retryCount - 1);

        double baseDelay =
            Math.min(exponentialDelay, maxDelayMs);

        double jitterFactor =
            1.0 + ((2.0 * randomValue - 1.0) * jitter);

        double adjustedDelay =
            baseDelay * jitterFactor;

        long boundedDelay = Math.max(
            1L,
            Math.min(
                maxDelayMs,
                Math.round(adjustedDelay)
            )
        );

        return Duration.ofMillis(boundedDelay);
    }
}

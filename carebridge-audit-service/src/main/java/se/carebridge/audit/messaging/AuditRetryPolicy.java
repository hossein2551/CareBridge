package se.carebridge.audit.messaging;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.util.concurrent.ThreadLocalRandom;

@ApplicationScoped
public class AuditRetryPolicy {

    @ConfigProperty(
        name = "carebridge.audit.retry.initial-delay-ms",
        defaultValue = "5000"
    )
    long initialDelayMs = 5000;

    @ConfigProperty(
        name = "carebridge.audit.retry.max-delay-ms",
        defaultValue = "300000"
    )
    long maxDelayMs = 300000;

    @ConfigProperty(
        name = "carebridge.audit.retry.multiplier",
        defaultValue = "2.0"
    )
    double multiplier = 2.0;

    @ConfigProperty(
        name = "carebridge.audit.retry.jitter",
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
            Math.min(maxDelayMs, exponentialDelay);

        if (jitter == 0.0) {

            return Math.max(
                1L,
                Math.min(
                    maxDelayMs,
                    Math.round(cappedDelay)
                )
            );
        }

        double randomFactor =
            1.0 + ThreadLocalRandom.current()
                .nextDouble(-jitter, jitter);

        long randomizedDelay =
            Math.round(cappedDelay * randomFactor);

        return Math.max(
            1L,
            Math.min(maxDelayMs, randomizedDelay)
        );
    }

    void validateConfiguration() {

        if (initialDelayMs < 1) {

            throw new IllegalStateException(
                "Initial retry delay must be positive"
            );
        }

        if (maxDelayMs < initialDelayMs) {

            throw new IllegalStateException(
                "Maximum retry delay must not be smaller than initial delay"
            );
        }

        if (!Double.isFinite(multiplier)
                || multiplier < 1.0) {

            throw new IllegalStateException(
                "Retry multiplier must be finite and at least 1.0"
            );
        }

        if (!Double.isFinite(jitter)
                || jitter < 0.0
                || jitter > 1.0) {

            throw new IllegalStateException(
                "Retry jitter must be between 0.0 and 1.0"
            );
        }
    }
}

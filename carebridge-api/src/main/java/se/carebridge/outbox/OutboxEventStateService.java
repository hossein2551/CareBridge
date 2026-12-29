package se.carebridge.outbox;

import java.time.Instant;
import java.util.Objects;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

@ApplicationScoped
@Transactional(Transactional.TxType.MANDATORY)
public class OutboxEventStateService {

    @Inject
    OutboxRetryPolicy retryPolicy;

    public void markPublished(OutboxEventEntity event) {

        requirePending(event);

        event.status = OutboxStatus.PUBLISHED;
        event.publishedAt = Instant.now();
        event.nextRetryAt = null;
        event.lastError = null;
    }

    public void scheduleRetry(
            OutboxEventEntity event,
            Throwable failure) {

        requirePending(event);
        Objects.requireNonNull(failure);

        incrementRetryCount(event);

        event.status = OutboxStatus.PENDING;
        event.publishedAt = null;

        event.nextRetryAt = Instant.now().plus(
            retryPolicy.calculateDelay(event.retryCount)
        );

        event.lastError =
            "TRANSIENT: "
                + failure.getClass().getSimpleName();
    }

    public void markFailed(
            OutboxEventEntity event,
            PermanentOutboxException failure) {

        requirePending(event);
        Objects.requireNonNull(failure);

        incrementRetryCount(event);

        event.status = OutboxStatus.FAILED;
        event.publishedAt = null;
        event.nextRetryAt = null;

        event.lastError =
            "PERMANENT: "
                + failure.getClass().getSimpleName();
    }

    private void incrementRetryCount(
            OutboxEventEntity event) {

        if (event.retryCount < Integer.MAX_VALUE) {

            event.retryCount++;
        }
    }

    private void requirePending(
            OutboxEventEntity event) {

        Objects.requireNonNull(
            event,
            "Outbox event must not be null"
        );

        if (event.status != OutboxStatus.PENDING) {

            throw new IllegalStateException(
                "Only pending events can change publication state"
            );
        }
    }
}

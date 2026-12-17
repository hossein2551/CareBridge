package se.carebridge.outbox;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.TimeoutException;

import org.jboss.logging.Logger;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

import se.carebridge.messaging.RabbitMqPublisher;

@ApplicationScoped
public class OutboxPublishingService {

    private static final Logger LOG =
        Logger.getLogger(OutboxPublishingService.class);

    @Inject
    OutboxRepository repository;

    @Inject
    RabbitMqPublisher publisher;

    @Inject
    OutboxFailureClassifier failureClassifier;

    @Inject
    OutboxEventStateService stateService;

    @Transactional(
        value = Transactional.TxType.REQUIRES_NEW,
        rollbackOn = Exception.class
    )
    public OutboxPublishResult publishNextEventWithRetry()
            throws IOException, TimeoutException,
                   InterruptedException {

        List<OutboxEventEntity> events =
            repository.findPendingEventsForUpdate(1);

        if (events.isEmpty()) {
            return OutboxPublishResult.NO_EVENT;
        }

        OutboxEventEntity event = events.get(0);

        try {

            String routingKey =
                resolveRoutingKey(event.eventType);

            publisher.publish(
                event.id,
                routingKey,
                event.eventType,
                event.payload
            );

        } catch (Exception failure) {

            OutboxFailureType failureType =
                failureClassifier.classify(failure);

            switch (failureType) {

                case TRANSIENT -> {

                    stateService.scheduleRetry(
                        event,
                        failure
                    );

                    LOG.warnf(
                        "Outbox retry scheduled: id=%s, "
                            + "retryCount=%d, nextRetryAt=%s, "
                            + "failureType=%s",
                        event.id,
                        event.retryCount,
                        event.nextRetryAt,
                        failure.getClass().getSimpleName()
                    );

                    return OutboxPublishResult.RETRY_SCHEDULED;
                }

                case PERMANENT -> {

                    stateService.markFailed(
                        event,
                        (PermanentOutboxException) failure
                    );

                    LOG.errorf(
                        "Outbox event permanently failed: id=%s",
                        event.id
                    );

                    return OutboxPublishResult.PERMANENT_FAILURE;
                }

                case INTERRUPTED -> {

                    Thread.currentThread().interrupt();

                    throw (InterruptedException) failure;
                }

                case UNEXPECTED -> {

                    throw failure;
                }
            }

            throw new IllegalStateException(
                "Unhandled outbox failure type"
            );
        }

        stateService.markPublished(event);

        LOG.debugf(
            "Event confirmed by RabbitMQ: id=%s, type=%s",
            event.id,
            event.eventType
        );

        return OutboxPublishResult.PUBLISHED;
    }

    private String resolveRoutingKey(String eventType) {

        if ("AppointmentCreated".equals(eventType)) {
            return "appointment.created";
        }

        throw new PermanentOutboxException(
            "Unsupported outbox event type"
        );
    }

}

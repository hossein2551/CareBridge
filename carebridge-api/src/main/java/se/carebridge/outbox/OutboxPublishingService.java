package se.carebridge.outbox;

import java.io.IOException;
import java.time.Instant;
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

    @Transactional(
        value = Transactional.TxType.REQUIRES_NEW,
        rollbackOn = Exception.class
    )
    public boolean publishNextEvent()
            throws IOException, TimeoutException,
                   InterruptedException {

        List<OutboxEventEntity> events =
            repository.findPendingEventsForUpdate(1);

        if (events.isEmpty()) {
            return false;
        }

        OutboxEventEntity event = events.get(0);

        String routingKey = resolveRoutingKey(
            event.eventType
        );

        try {

            publisher.publish(
                event.id,
                routingKey,
                event.eventType,
                event.payload
            );

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();
            throw e;
        }

        event.status = OutboxStatus.PUBLISHED;
        event.publishedAt = Instant.now();
        event.nextRetryAt = null;
        event.lastError = null;

        LOG.debugf(
            "Event confirmed by RabbitMQ: id=%s, type=%s",
            event.id,
            event.eventType
        );

        return true;
    }

    private String resolveRoutingKey(String eventType) {

        return switch (eventType) {

            case "AppointmentCreated" ->
                "appointment.created";

            default -> throw new IllegalArgumentException(
                "Unsupported event type: " + eventType
            );
        };
    }
}
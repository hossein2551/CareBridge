package se.carebridge.outbox;

import java.util.HashMap;
import java.util.Map;

import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;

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

            try (Scope scope = restoreTraceContext(event).makeCurrent()) {
                publisher.publish(
                    event.id,
                    routingKey,
                    event.eventType,
                    event.payload
                );
            }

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

    private static final TextMapGetter<Map<String, String>> TRACE_GETTER =
        new TextMapGetter<>() {

            @Override
            public Iterable<String> keys(Map<String, String> carrier) {
                return carrier.keySet();
            }

            @Override
            public String get(Map<String, String> carrier, String key) {
                return carrier == null ? null : carrier.get(key);
            }
        };

    private Context restoreTraceContext(OutboxEventEntity event) {

        Map<String, String> headers = new HashMap<>();

        if (event.traceParent != null) {
            headers.put("traceparent", event.traceParent);
        }

        if (event.traceState != null) {
            headers.put("tracestate", event.traceState);
        }

        return W3CTraceContextPropagator.getInstance().extract(
            Context.root(),
            headers,
            TRACE_GETTER
        );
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

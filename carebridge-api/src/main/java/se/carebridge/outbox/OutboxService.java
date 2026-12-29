package se.carebridge.outbox;

import java.util.HashMap;
import java.util.Map;

import io.opentelemetry.context.Context;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;

@ApplicationScoped
public class OutboxService {

    @Inject
    ObjectMapper objectMapper;

    @Transactional(Transactional.TxType.MANDATORY)
    public OutboxEventEntity createEvent(
            String aggregateType,
            Long aggregateId,
            String eventType,
            Object payload) {

        OutboxEventEntity event = new OutboxEventEntity();

        event.aggregateType = aggregateType;
        event.aggregateId = aggregateId;
        event.eventType = eventType;

        try {
            event.payload = objectMapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(
                "Failed to serialize outbox event", e
            );
        }

        Map<String, String> traceHeaders = new HashMap<>();

        W3CTraceContextPropagator.getInstance().inject(
            Context.current(),
            traceHeaders,
            Map::put
        );

        event.traceParent = traceHeaders.get("traceparent");
        event.traceState = traceHeaders.get("tracestate");

        event.persist();

        return event;
    }
}
package se.carebridge.audit;

import java.time.Instant;
import java.util.UUID;

public record AuditEventResponse(
    UUID id,
    UUID eventId,
    String eventType,
    String aggregateType,
    Long aggregateId,
    String routingKey,
    String sourceService,
    Long healthcareUnitId,
    Instant recordedAt
) {
    public static AuditEventResponse from(AuditEventEntity event) {
        return new AuditEventResponse(
            event.id,
            event.eventId,
            event.eventType,
            event.aggregateType,
            event.aggregateId,
            event.routingKey,
            event.sourceService,
            event.healthcareUnitId,
            event.recordedAt
        );
    }
}

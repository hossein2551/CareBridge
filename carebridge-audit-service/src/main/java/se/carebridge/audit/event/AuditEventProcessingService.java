package se.carebridge.audit.event;

import se.carebridge.audit.AuditEventEntity;
import se.carebridge.audit.AuditEventRepository;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;

import java.util.Objects;
import java.util.UUID;

@ApplicationScoped
public class AuditEventProcessingService {

    @Inject
    EntityManager entityManager;

    @Inject
    AuditEventRepository repository;

    @Transactional(
        value = Transactional.TxType.REQUIRES_NEW,
        rollbackOn = Exception.class
    )
    public AuditProcessingResult process(
            AuditEventParser.ParsedEvent event) {

        validateEvent(event);

        int inserted = entityManager.createNativeQuery("""
            INSERT INTO audit_events (
                id,
                event_id,
                event_type,
                aggregate_type,
                aggregate_id,
                routing_key,
                source_service,
                healthcare_unit_id,
                recorded_at
            )
            VALUES (
                :id,
                :eventId,
                :eventType,
                :aggregateType,
                :aggregateId,
                :routingKey,
                :sourceService,
                :healthcareUnitId,
                CURRENT_TIMESTAMP
            )
            ON CONFLICT (event_id) DO NOTHING
            """)
            .setParameter("id", UUID.randomUUID())
            .setParameter("eventId", event.eventId())
            .setParameter("eventType", event.eventType())
            .setParameter(
                "aggregateType",
                event.aggregateType()
            )
            .setParameter(
                "aggregateId",
                event.aggregateId()
            )
            .setParameter(
                "routingKey",
                event.routingKey()
            )
            .setParameter(
                "sourceService",
                event.sourceService()
            )
            .setParameter(
                "healthcareUnitId",
                event.healthcareUnitId()
            )
            .executeUpdate();

        if (inserted == 1) {
            return AuditProcessingResult.CREATED;
        }

        if (inserted != 0) {

            throw new IllegalStateException(
                "Unexpected audit insert result"
            );
        }

        AuditEventEntity existing = repository
            .findByEventId(event.eventId())
            .orElseThrow(() ->
                new IllegalStateException(
                    "Existing audit event could not be found"
                )
            );

        if (!matchesExistingEvent(existing, event)) {

            throw new AuditEventConflictException(
                "Event ID already exists with different audit metadata"
            );
        }

        if (existing.recordedAt == null) {

            throw new IllegalStateException(
                "Existing audit event has no recorded timestamp"
            );
        }

        return AuditProcessingResult.DUPLICATE;
    }

    private boolean matchesExistingEvent(
            AuditEventEntity existing,
            AuditEventParser.ParsedEvent event) {

        return Objects.equals(
                existing.eventId,
                event.eventId()
            )
            && Objects.equals(
                existing.eventType,
                event.eventType()
            )
            && Objects.equals(
                existing.aggregateType,
                event.aggregateType()
            )
            && Objects.equals(
                existing.aggregateId,
                event.aggregateId()
            )
            && Objects.equals(
                existing.routingKey,
                event.routingKey()
            )
            && Objects.equals(
                existing.sourceService,
                event.sourceService()
            )
            && Objects.equals(
                existing.healthcareUnitId,
                event.healthcareUnitId()
            );
    }

    private void validateEvent(
            AuditEventParser.ParsedEvent event) {

        if (event == null) {

            throw new InvalidEventException(
                "Parsed audit event is required"
            );
        }

        if (event.eventId() == null) {

            throw new InvalidEventException(
                "Audit event ID is required"
            );
        }

        if (!"AppointmentCreated".equals(
                event.eventType())) {

            throw new InvalidEventException(
                "Unsupported audit event type"
            );
        }

        if (!"Appointment".equals(
                event.aggregateType())) {

            throw new InvalidEventException(
                "Unsupported audit aggregate type"
            );
        }

        if (event.aggregateId() == null
                || event.aggregateId() <= 0) {

            throw new InvalidEventException(
                "Audit aggregate ID must be positive"
            );
        }

        if (!"appointment.created".equals(
                event.routingKey())) {

            throw new InvalidEventException(
                "Unsupported audit routing key"
            );
        }

        if (!"carebridge-api".equals(
                event.sourceService())) {

            throw new InvalidEventException(
                "Unsupported audit source service"
            );
        }

        if (event.healthcareUnitId() == null
                || event.healthcareUnitId() <= 0) {

            throw new InvalidEventException(
                "Audit healthcare unit ID must be positive"
            );
        }
    }
}

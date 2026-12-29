package se.carebridge.audit;

import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.UUID;

final class AuditTestData {

    private AuditTestData() {
    }

    static AuditEventEntity createEvent() {
        return createEvent(UUID.randomUUID(), 1001L, 2001L);
    }

    static AuditEventEntity createEvent(
            UUID eventId,
            long appointmentId,
            long healthcareUnitId) {

        AuditEventEntity event = new AuditEventEntity();

        event.eventId = eventId;
        event.eventType = "AppointmentCreated";
        event.aggregateType = "Appointment";
        event.aggregateId = appointmentId;
        event.routingKey = "appointment.created";
        event.sourceService = "carebridge-api";
        event.healthcareUnitId = healthcareUnitId;

        return event;
    }

    static AuditEventEntity persist(
            EntityManager entityManager,
            AuditEventEntity event) {

        AuditTestDatabaseGuard.verify(entityManager);

        entityManager.persist(event);
        entityManager.flush();
        entityManager.detach(event);

        AuditEventEntity saved = entityManager.find(
            AuditEventEntity.class,
            event.id
        );

        if (saved == null) {
            throw new IllegalStateException(
                "Persisted audit event could not be loaded"
            );
        }

        event.recordedAt = saved.recordedAt;

        return event;
    }

    static UUID insertAt(
            EntityManager entityManager,
            AuditEventEntity event,
            Instant recordedAt) {

        AuditTestDatabaseGuard.verify(entityManager);

        entityManager.createNativeQuery(
                """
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
                ) VALUES (
                    :id,
                    :eventId,
                    :eventType,
                    :aggregateType,
                    :aggregateId,
                    :routingKey,
                    :sourceService,
                    :healthcareUnitId,
                    :recordedAt
                )
                """
            )
            .setParameter("id", event.id)
            .setParameter("eventId", event.eventId)
            .setParameter("eventType", event.eventType)
            .setParameter("aggregateType", event.aggregateType)
            .setParameter("aggregateId", event.aggregateId)
            .setParameter("routingKey", event.routingKey)
            .setParameter("sourceService", event.sourceService)
            .setParameter(
                "healthcareUnitId",
                event.healthcareUnitId
            )
            .setParameter("recordedAt", recordedAt)
            .executeUpdate();

        return event.id;
    }
}

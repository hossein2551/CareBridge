package se.carebridge.audit;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class AuditEventRepository {

    private static final int MAX_PAGE_SIZE = 100;

    @Inject
    EntityManager entityManager;

    public Optional<AuditEventEntity> findByEventId(UUID eventId) {
        if (eventId == null) {
            throw new IllegalArgumentException("Event ID is required");
        }

        return entityManager.createQuery(
                "FROM AuditEventEntity a WHERE a.eventId = :eventId",
                AuditEventEntity.class
            )
            .setParameter("eventId", eventId)
            .setMaxResults(1)
            .getResultList()
            .stream()
            .findFirst();
    }

    public boolean existsByEventId(UUID eventId) {
        return findByEventId(eventId).isPresent();
    }

    public List<AuditEventEntity> findByAggregate(
            String aggregateType,
            Long aggregateId,
            int offset,
            int limit) {

        validateText(aggregateType, 100, "Aggregate type");
        validateId(aggregateId, "Aggregate ID");
        validatePage(offset, limit);

        return entityManager.createQuery(
                """
                FROM AuditEventEntity a
                WHERE a.aggregateType = :aggregateType
                  AND a.aggregateId = :aggregateId
                ORDER BY a.recordedAt DESC, a.id DESC
                """,
                AuditEventEntity.class
            )
            .setParameter("aggregateType", aggregateType)
            .setParameter("aggregateId", aggregateId)
            .setFirstResult(offset)
            .setMaxResults(limit)
            .getResultList();
    }

    public List<AuditEventEntity> findByEventType(
            String eventType,
            int offset,
            int limit) {

        validateText(eventType, 100, "Event type");
        validatePage(offset, limit);

        return entityManager.createQuery(
                """
                FROM AuditEventEntity a
                WHERE a.eventType = :eventType
                ORDER BY a.recordedAt DESC, a.id DESC
                """,
                AuditEventEntity.class
            )
            .setParameter("eventType", eventType)
            .setFirstResult(offset)
            .setMaxResults(limit)
            .getResultList();
    }

    public List<AuditEventEntity> findByHealthcareUnit(
            Long healthcareUnitId,
            int offset,
            int limit) {

        validateId(healthcareUnitId, "Healthcare unit ID");
        validatePage(offset, limit);

        return entityManager.createQuery(
                """
                FROM AuditEventEntity a
                WHERE a.healthcareUnitId = :healthcareUnitId
                ORDER BY a.recordedAt DESC, a.id DESC
                """,
                AuditEventEntity.class
            )
            .setParameter("healthcareUnitId", healthcareUnitId)
            .setFirstResult(offset)
            .setMaxResults(limit)
            .getResultList();
    }

    public List<AuditEventEntity> findByRecordedAtBetween(
            Instant from,
            Instant to,
            int offset,
            int limit) {

        if (from == null || to == null || !from.isBefore(to)) {
            throw new IllegalArgumentException("Invalid time range");
        }

        validatePage(offset, limit);

        return entityManager.createQuery(
                """
                FROM AuditEventEntity a
                WHERE a.recordedAt >= :from
                  AND a.recordedAt < :to
                ORDER BY a.recordedAt DESC, a.id DESC
                """,
                AuditEventEntity.class
            )
            .setParameter("from", from)
            .setParameter("to", to)
            .setFirstResult(offset)
            .setMaxResults(limit)
            .getResultList();
    }

    public List<AuditEventEntity> findRecent(int offset, int limit) {
        validatePage(offset, limit);

        return entityManager.createQuery(
                """
                FROM AuditEventEntity a
                ORDER BY a.recordedAt DESC, a.id DESC
                """,
                AuditEventEntity.class
            )
            .setFirstResult(offset)
            .setMaxResults(limit)
            .getResultList();
    }

    public long count() {
        return entityManager.createQuery(
                "SELECT COUNT(a) FROM AuditEventEntity a",
                Long.class
            )
            .getSingleResult();
    }

    private static void validateText(
            String value,
            int maxLength,
            String field) {

        if (value == null || value.isBlank()
                || value.length() > maxLength) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static void validateId(Long value, String field) {
        if (value == null || value <= 0) {
            throw new IllegalArgumentException(field + " is invalid");
        }
    }

    private static void validatePage(int offset, int limit) {
        if (offset < 0) {
            throw new IllegalArgumentException(
                "Offset must not be negative"
            );
        }

        if (limit < 1 || limit > MAX_PAGE_SIZE) {
            throw new IllegalArgumentException(
                "Limit must be between 1 and " + MAX_PAGE_SIZE
            );
        }
    }
}

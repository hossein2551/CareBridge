package se.carebridge.audit;

import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventEntityTest {

    @Inject
    EntityManager entityManager;

    @BeforeEach
    void verifyTestDatabase() {
        AuditTestDatabaseGuard.verify(entityManager);
    }

    @Test
    void shouldUseIsolatedTestDatabase() {
        assertDoesNotThrow(
            () -> AuditTestDatabaseGuard.verify(entityManager)
        );
    }

    @Test
    @TestTransaction
    void shouldPersistAuditEventWithAllFields() {

        UUID eventId = UUID.randomUUID();

        AuditEventEntity event = AuditTestData.createEvent(
            eventId,
            1001L,
            2001L
        );

        AuditTestData.persist(entityManager, event);

        entityManager.clear();

        AuditEventEntity saved = entityManager.find(
            AuditEventEntity.class,
            event.id
        );

        assertNotNull(saved);

        assertAll(
            () -> assertEquals(event.id, saved.id),
            () -> assertEquals(eventId, saved.eventId),
            () -> assertEquals(
                "AppointmentCreated", saved.eventType
            ),
            () -> assertEquals(
                "Appointment", saved.aggregateType
            ),
            () -> assertEquals(1001L, saved.aggregateId),
            () -> assertEquals(
                "appointment.created", saved.routingKey
            ),
            () -> assertEquals(
                "carebridge-api", saved.sourceService
            ),
            () -> assertEquals(
                2001L, saved.healthcareUnitId
            ),
            () -> assertNotNull(saved.recordedAt)
        );
    }

    @Test
    @TestTransaction
    void shouldGenerateUniquePrimaryKeys() {

        AuditEventEntity first = AuditTestData.createEvent();
        AuditEventEntity second = AuditTestData.createEvent();

        AuditTestData.persist(entityManager, first);
        AuditTestData.persist(entityManager, second);

        assertNotNull(first.id);
        assertNotNull(second.id);
        assertNotEquals(first.id, second.id);
    }

    @Test
    @TestTransaction
    void shouldGenerateRecordedAtInDatabase() {

        Instant databaseTime = (Instant) entityManager
            .createNativeQuery(
                "SELECT CURRENT_TIMESTAMP",
                Instant.class
            )
            .getSingleResult();

        AuditEventEntity event = AuditTestData.createEvent();

        assertNull(event.recordedAt);

        AuditTestData.persist(entityManager, event);

        assertNotNull(event.recordedAt);
        assertEquals(databaseTime, event.recordedAt);
    }

    @Test
    @TestTransaction
    void shouldReadPersistedEventAfterClearingContext() {

        AuditEventEntity event = AuditTestData.createEvent();

        AuditTestData.persist(entityManager, event);

        UUID id = event.id;
        UUID eventId = event.eventId;
        Instant recordedAt = event.recordedAt;

        entityManager.clear();

        AuditEventEntity saved = entityManager.find(
            AuditEventEntity.class,
            id
        );

        assertNotNull(saved);
        assertNotSame(event, saved);
        assertEquals(eventId, saved.eventId);
        assertEquals(recordedAt, saved.recordedAt);
    }

    @Test
    @TestTransaction
    void shouldPersistMultipleDistinctEvents() {

        AuditEventEntity first = AuditTestData.createEvent(
            UUID.randomUUID(),
            1001L,
            2001L
        );

        AuditEventEntity second = AuditTestData.createEvent(
            UUID.randomUUID(),
            1002L,
            2002L
        );

        AuditTestData.persist(entityManager, first);
        AuditTestData.persist(entityManager, second);

        entityManager.clear();

        Long count = entityManager.createQuery(
                """
                SELECT COUNT(a)
                FROM AuditEventEntity a
                WHERE a.eventId IN :eventIds
                """,
                Long.class
            )
            .setParameter(
                "eventIds",
                java.util.List.of(first.eventId, second.eventId)
            )
            .getSingleResult();

        assertEquals(2L, count.longValue());
    }
}

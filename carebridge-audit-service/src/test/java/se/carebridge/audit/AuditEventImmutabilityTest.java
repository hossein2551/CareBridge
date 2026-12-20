package se.carebridge.audit;

import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.UUID;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventImmutabilityTest {

    private static final Instant ORIGINAL_TIME =
        Instant.parse("2026-01-01T10:00:00Z");

    @Inject
    EntityManager entityManager;

    @Inject
    AuditEventRepository repository;

    @BeforeEach
    void verifyTestDatabase() {
        AuditTestDatabaseGuard.verify(entityManager);
    }

    private void verifyImmutable(
            Consumer<AuditEventEntity> modification) {

        AuditEventEntity original =
            AuditTestData.createEvent(
                UUID.randomUUID(),
                1001L,
                2001L
            );

        UUID originalId = original.id;
        UUID originalEventId = original.eventId;

        AuditTestData.insertAt(
            entityManager,
            original,
            ORIGINAL_TIME
        );

        entityManager.clear();

        AuditEventEntity managed = entityManager.find(
            AuditEventEntity.class,
            originalId
        );

        assertNotNull(managed);
        assertTrue(entityManager.contains(managed));

        modification.accept(managed);

        entityManager.flush();
        entityManager.clear();

        AuditEventEntity reloaded = entityManager.find(
            AuditEventEntity.class,
            originalId
        );

        assertNotNull(reloaded);
        assertNotSame(managed, reloaded);

        assertAll(
            () -> assertEquals(
                originalId, reloaded.id),

            () -> assertEquals(
                originalEventId, reloaded.eventId),

            () -> assertEquals(
                "AppointmentCreated", reloaded.eventType),

            () -> assertEquals(
                "Appointment", reloaded.aggregateType),

            () -> assertEquals(
                1001L, reloaded.aggregateId),

            () -> assertEquals(
                "appointment.created", reloaded.routingKey),

            () -> assertEquals(
                "carebridge-api", reloaded.sourceService),

            () -> assertEquals(
                2001L, reloaded.healthcareUnitId),

            () -> assertEquals(
                ORIGINAL_TIME, reloaded.recordedAt)
        );

        assertTrue(
            repository.existsByEventId(originalEventId)
        );
    }

    @Test
    @TestTransaction
    void shouldPreserveOriginalEventId() {

        UUID replacement = UUID.randomUUID();

        verifyImmutable(event -> {

            event.eventId = replacement;

            assertEquals(replacement, event.eventId);
        });

        assertFalse(
            repository.existsByEventId(replacement)
        );
    }

    @Test
    @TestTransaction
    void shouldPreserveOriginalEventType() {

        verifyImmutable(event -> {

            event.eventType = "SyntheticModifiedEvent";

            assertEquals(
                "SyntheticModifiedEvent",
                event.eventType
            );
        });
    }

    @Test
    @TestTransaction
    void shouldPreserveOriginalAggregate() {

        verifyImmutable(event -> {

            event.aggregateType = "ModifiedAggregate";
            event.aggregateId = 9999L;

            assertEquals(
                "ModifiedAggregate", event.aggregateType
            );

            assertEquals(9999L, event.aggregateId);
        });
    }

    @Test
    @TestTransaction
    void shouldPreserveOriginalRoutingKey() {

        verifyImmutable(event -> {

            event.routingKey = "appointment.modified";

            assertEquals(
                "appointment.modified",
                event.routingKey
            );
        });
    }

    @Test
    @TestTransaction
    void shouldPreserveOriginalSourceService() {

        verifyImmutable(event -> {

            event.sourceService = "modified-service";

            assertEquals(
                "modified-service",
                event.sourceService
            );
        });
    }

    @Test
    @TestTransaction
    void shouldPreserveOriginalHealthcareUnit() {

        verifyImmutable(event -> {

            event.healthcareUnitId = 9999L;

            assertEquals(
                9999L, event.healthcareUnitId
            );
        });
    }

    @Test
    @TestTransaction
    void shouldPreserveOriginalRecordedAt() {

        Instant replacement =
            ORIGINAL_TIME.plusSeconds(3600);

        verifyImmutable(event -> {

            event.recordedAt = replacement;

            assertEquals(
                replacement, event.recordedAt
            );
        });
    }

    @Test
    @TestTransaction
    void shouldPreserveAllFieldsAfterCombinedModification() {

        UUID replacement = UUID.randomUUID();

        long before = repository.count();

        verifyImmutable(event -> {

            event.eventId = replacement;
            event.eventType = "SyntheticModifiedEvent";
            event.aggregateType = "ModifiedAggregate";
            event.aggregateId = 9999L;
            event.routingKey = "appointment.modified";
            event.sourceService = "modified-service";
            event.healthcareUnitId = 9999L;
            event.recordedAt =
                ORIGINAL_TIME.plusSeconds(3600);

            assertAll(
                () -> assertEquals(
                    replacement, event.eventId),

                () -> assertEquals(
                    "SyntheticModifiedEvent", event.eventType),

                () -> assertEquals(
                    "ModifiedAggregate", event.aggregateType),

                () -> assertEquals(
                    9999L, event.aggregateId),

                () -> assertEquals(
                    "appointment.modified", event.routingKey),

                () -> assertEquals(
                    "modified-service", event.sourceService),

                () -> assertEquals(
                    9999L, event.healthcareUnitId),

                () -> assertEquals(
                    ORIGINAL_TIME.plusSeconds(3600),
                    event.recordedAt)
            );
        });

        assertEquals(before + 1, repository.count());

        assertFalse(
            repository.existsByEventId(replacement)
        );
    }
}

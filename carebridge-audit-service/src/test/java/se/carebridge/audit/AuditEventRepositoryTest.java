package se.carebridge.audit;

import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventRepositoryTest {

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    @BeforeEach
    void verifyTestDatabase() {
        AuditTestDatabaseGuard.verify(entityManager);
    }

    private AuditEventEntity createEvent(
            long aggregateId,
            long healthcareUnitId,
            Instant recordedAt) {

        AuditEventEntity event = AuditTestData.createEvent(
            UUID.randomUUID(),
            aggregateId,
            healthcareUnitId
        );

        AuditTestData.insertAt(
            entityManager,
            event,
            recordedAt
        );

        return event;
    }

    private Instant testTime() {
        return Instant.parse("2026-01-01T10:00:00Z");
    }

    @Test
    @TestTransaction
    void shouldFindExistingEventById() {

        AuditEventEntity event = createEvent(
            1001L, 2001L, testTime()
        );

        AuditEventEntity result = repository
            .findByEventId(event.eventId)
            .orElseThrow();

        assertEquals(event.id, result.id);
        assertEquals(event.eventId, result.eventId);
        assertEquals(event.aggregateId, result.aggregateId);
        assertEquals(event.healthcareUnitId, result.healthcareUnitId);
        assertEquals(testTime(), result.recordedAt);
    }

    @Test
    @TestTransaction
    void shouldReturnEmptyForUnknownEventId() {

        assertTrue(
            repository.findByEventId(
                UUID.randomUUID()
            ).isEmpty()
        );
    }

    @Test
    @TestTransaction
    void shouldConfirmExistingEvent() {

        AuditEventEntity event = createEvent(
            1001L, 2001L, testTime()
        );

        assertTrue(repository.existsByEventId(event.eventId));
    }

    @Test
    @TestTransaction
    void shouldReturnFalseForUnknownEvent() {

        assertFalse(
            repository.existsByEventId(UUID.randomUUID())
        );
    }

    @Test
    @TestTransaction
    void shouldFilterByAggregateTypeAndId() {

        AuditEventEntity expected = createEvent(
            1001L, 2001L, testTime()
        );

        createEvent(1002L, 2001L, testTime());

        AuditEventEntity otherType = AuditTestData.createEvent(
            UUID.randomUUID(), 1001L, 2001L
        );

        otherType.aggregateType = "OtherAggregate";

        AuditTestData.insertAt(
            entityManager, otherType, testTime()
        );

        List<AuditEventEntity> results =
            repository.findByAggregate(
                "Appointment", 1001L, 0, 100
            );

        assertEquals(1, results.size());
        assertEquals(expected.eventId, results.getFirst().eventId);
    }

    @Test
    @TestTransaction
    void shouldFilterByEventType() {

        AuditEventEntity expected = createEvent(
            1001L, 2001L, testTime()
        );

        AuditEventEntity other = AuditTestData.createEvent();

        other.eventType = "SyntheticOtherEvent";

        AuditTestData.insertAt(
            entityManager, other, testTime()
        );

        List<AuditEventEntity> results =
            repository.findByEventType(
                "AppointmentCreated", 0, 100
            );

        assertEquals(1, results.size());
        assertEquals(expected.eventId, results.getFirst().eventId);
    }

    @Test
    @TestTransaction
    void shouldFilterByHealthcareUnit() {

        AuditEventEntity expected = createEvent(
            1001L, 2001L, testTime()
        );

        createEvent(1002L, 2002L, testTime());

        List<AuditEventEntity> results =
            repository.findByHealthcareUnit(
                2001L, 0, 100
            );

        assertEquals(1, results.size());
        assertEquals(expected.eventId, results.getFirst().eventId);
    }

    @Test
    @TestTransaction
    void shouldFilterByHalfOpenTimeRange() {

        Instant from = testTime();
        Instant to = from.plusSeconds(60);

        createEvent(1001L, 2001L, from.minusSeconds(1));

        AuditEventEntity atStart = createEvent(
            1002L, 2001L, from
        );

        AuditEventEntity inside = createEvent(
            1003L, 2001L, from.plusSeconds(30)
        );

        createEvent(1004L, 2001L, to);
        createEvent(1005L, 2001L, to.plusSeconds(1));

        List<AuditEventEntity> results =
            repository.findByRecordedAtBetween(
                from, to, 0, 100
            );

        assertEquals(
            List.of(inside.eventId, atStart.eventId),
            results.stream()
                .map(event -> event.eventId)
                .toList()
        );
    }

    @Test
    @TestTransaction
    void shouldReturnEmptyResultsWhenNothingMatches() {

        createEvent(1001L, 2001L, testTime());

        assertTrue(repository.findByAggregate(
            "Appointment", 9999L, 0, 100
        ).isEmpty());

        assertTrue(repository.findByEventType(
            "UnknownEvent", 0, 100
        ).isEmpty());

        assertTrue(repository.findByHealthcareUnit(
            9999L, 0, 100
        ).isEmpty());

        assertTrue(repository.findByRecordedAtBetween(
            testTime().plusSeconds(60),
            testTime().plusSeconds(120),
            0, 100
        ).isEmpty());
    }

    @Test
    @TestTransaction
    void shouldCountStoredEvents() {

        long before = repository.count();

        createEvent(1001L, 2001L, testTime());
        createEvent(1002L, 2001L, testTime());
        createEvent(1003L, 2002L, testTime());

        assertEquals(before + 3, repository.count());
    }

    @Test
    void shouldRejectNullEventId() {

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByEventId(null));

        assertThrows(IllegalArgumentException.class,
            () -> repository.existsByEventId(null));
    }

    @Test
    void shouldRejectInvalidAggregateParameters() {

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByAggregate(
                null, 1001L, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByAggregate(
                "   ", 1001L, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByAggregate(
                "X".repeat(101), 1001L, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByAggregate(
                "Appointment", null, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByAggregate(
                "Appointment", 0L, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByAggregate(
                "Appointment", -1L, 0, 10));
    }

    @Test
    void shouldRejectInvalidEventTypes() {

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByEventType(null, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByEventType("   ", 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByEventType(
                "X".repeat(101), 0, 10));
    }

    @Test
    void shouldRejectInvalidHealthcareUnitIds() {

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByHealthcareUnit(null, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByHealthcareUnit(0L, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByHealthcareUnit(-1L, 0, 10));
    }

    @Test
    void shouldRejectInvalidTimeRanges() {

        Instant now = testTime();

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByRecordedAtBetween(
                null, now, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByRecordedAtBetween(
                now, null, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByRecordedAtBetween(
                now, now, 0, 10));

        assertThrows(IllegalArgumentException.class,
            () -> repository.findByRecordedAtBetween(
                now, now.minusSeconds(1), 0, 10));
    }
}

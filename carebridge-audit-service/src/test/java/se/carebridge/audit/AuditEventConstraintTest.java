package se.carebridge.audit;

import io.quarkus.test.TestTransaction;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventConstraintTest {

    @Inject
    EntityManager entityManager;

    @BeforeEach
    void verifyTestDatabase() {
        AuditTestDatabaseGuard.verify(entityManager);
    }

    private void insert(AuditEventEntity event) {
        AuditTestData.insertAt(
            entityManager,
            event,
            Instant.parse("2026-01-01T10:00:00Z")
        );
    }

    private void assertSqlState(
            String expectedState,
            AuditEventEntity event) {

        RuntimeException exception = assertThrows(
            RuntimeException.class,
            () -> insert(event)
        );

        Throwable cause = exception;

        while (cause != null) {
            if (cause instanceof SQLException sqlException) {
                assertEquals(
                    expectedState,
                    sqlException.getSQLState()
                );
                return;
            }

            cause = cause.getCause();
        }

        fail("Expected PostgreSQL SQLSTATE: " + expectedState);
    }

    @Test
    @TestTransaction
    void shouldRejectDuplicateEventId() {

        UUID eventId = UUID.randomUUID();

        AuditEventEntity first = AuditTestData.createEvent(
            eventId, 1001L, 2001L
        );

        AuditEventEntity duplicate = AuditTestData.createEvent(
            eventId, 1002L, 2002L
        );

        insert(first);

        assertSqlState("23505", duplicate);
    }

    @Test
    @TestTransaction
    void shouldRejectDuplicatePrimaryKey() {

        AuditEventEntity first = AuditTestData.createEvent();
        AuditEventEntity duplicate = AuditTestData.createEvent();

        duplicate.id = first.id;

        insert(first);

        assertSqlState("23505", duplicate);
    }

    @Test
    @TestTransaction
    void shouldRejectMissingEventId() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.eventId = null;

        assertSqlState("23502", event);
    }

    @Test
    @TestTransaction
    void shouldRejectZeroAggregateId() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.aggregateId = 0L;

        assertSqlState("23514", event);
    }

    @Test
    @TestTransaction
    void shouldRejectNegativeAggregateId() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.aggregateId = -1L;

        assertSqlState("23514", event);
    }

    @Test
    @TestTransaction
    void shouldRejectZeroHealthcareUnitId() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.healthcareUnitId = 0L;

        assertSqlState("23514", event);
    }

    @Test
    @TestTransaction
    void shouldRejectNegativeHealthcareUnitId() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.healthcareUnitId = -1L;

        assertSqlState("23514", event);
    }

    @Test
    @TestTransaction
    void shouldRejectBlankEventType() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.eventType = "   ";

        assertSqlState("23514", event);
    }

    @Test
    @TestTransaction
    void shouldRejectBlankAggregateType() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.aggregateType = "   ";

        assertSqlState("23514", event);
    }

    @Test
    @TestTransaction
    void shouldRejectBlankRoutingKey() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.routingKey = "   ";

        assertSqlState("23514", event);
    }

    @Test
    @TestTransaction
    void shouldRejectBlankSourceService() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.sourceService = "   ";

        assertSqlState("23514", event);
    }

    @Test
    @TestTransaction
    void shouldRejectOversizedEventType() {

        AuditEventEntity event = AuditTestData.createEvent();
        event.eventType = "X".repeat(101);

        assertSqlState("22001", event);
    }
}

package se.carebridge.audit.event;

import se.carebridge.audit.AuditEventEntity;
import se.carebridge.audit.AuditEventRepository;

import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import io.quarkus.narayana.jta.QuarkusTransaction;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventProcessingServiceTest {

    @Inject
    AuditEventProcessingService service;

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    private final List<UUID> testEventIds =
        new ArrayList<>();

    private void verifyTestDatabase() {

        Object[] identity = (Object[]) entityManager
            .createNativeQuery(
                "SELECT current_database(), current_user"
            )
            .getSingleResult();

        if (!"carebridge_audit_test_db".equals(identity[0])
                || !"carebridge_audit_user".equals(identity[1])) {

            throw new IllegalStateException(
                "Unsafe audit test database configuration"
            );
        }
    }

    @BeforeEach
    void verifyDatabase() {
        verifyTestDatabase();
    }

    @AfterEach
    void cleanup() {

        QuarkusTransaction.requiringNew().run(() -> {

            verifyTestDatabase();

            for (UUID eventId : testEventIds) {

                entityManager.createNativeQuery("""
                    DELETE FROM audit_events
                    WHERE event_id = :eventId
                    """)
                    .setParameter("eventId", eventId)
                    .executeUpdate();
            }
        });

        testEventIds.clear();
    }

    private UUID newEventId() {

        UUID eventId = UUID.randomUUID();

        testEventIds.add(eventId);

        return eventId;
    }

    private AuditEventParser.ParsedEvent event(
            UUID eventId) {

        return new AuditEventParser.ParsedEvent(
            eventId,
            "AppointmentCreated",
            "Appointment",
            1001L,
            "appointment.created",
            "carebridge-api",
            2001L
        );
    }

    private AuditEventEntity find(UUID eventId) {

        return repository.findByEventId(eventId)
            .orElseThrow();
    }

    private void assertRejected(
            AuditEventParser.ParsedEvent event) {

        long before = repository.count();

        assertThrows(
            InvalidEventException.class,
            () -> service.process(event)
        );

        assertEquals(before, repository.count());

        if (event != null && event.eventId() != null) {

            assertFalse(
                repository.existsByEventId(event.eventId())
            );
        }
    }

    @Test
    void shouldRegisterValidAuditEvent() {

        UUID eventId = newEventId();

        long before = repository.count();

        assertEquals(
            AuditProcessingResult.CREATED,
            service.process(event(eventId))
        );

        assertTrue(repository.existsByEventId(eventId));

        assertEquals(before + 1, repository.count());
    }

    @Test
    void shouldPersistAllAuditMetadata() {

        UUID eventId = newEventId();

        assertEquals(
            AuditProcessingResult.CREATED,
            service.process(event(eventId))
        );

        AuditEventEntity saved = find(eventId);

        assertNotNull(saved.id);
        assertEquals(eventId, saved.eventId);
        assertEquals("AppointmentCreated", saved.eventType);
        assertEquals("Appointment", saved.aggregateType);
        assertEquals(1001L, saved.aggregateId);
        assertEquals("appointment.created", saved.routingKey);
        assertEquals("carebridge-api", saved.sourceService);
        assertEquals(2001L, saved.healthcareUnitId);
        assertNotNull(saved.recordedAt);
    }

    @Test
    void shouldGenerateRecordedTimestampInDatabase() {

        UUID eventId = newEventId();

        Instant before = (Instant) entityManager.createNativeQuery(
            "SELECT CURRENT_TIMESTAMP",
            Instant.class
        ).getSingleResult();

        assertEquals(
            AuditProcessingResult.CREATED,
            service.process(event(eventId))
        );

        Instant after = (Instant) entityManager.createNativeQuery(
            "SELECT CURRENT_TIMESTAMP",
            Instant.class
        ).getSingleResult();

        Instant recordedAt = find(eventId).recordedAt;

        assertNotNull(recordedAt);

        assertFalse(recordedAt.isBefore(before));
        assertFalse(recordedAt.isAfter(after));
    }

    @Test
    void shouldRegisterDistinctEventsSeparately() {

        UUID firstId = newEventId();
        UUID secondId = newEventId();

        long before = repository.count();

        assertEquals(
            AuditProcessingResult.CREATED,
            service.process(event(firstId))
        );

        assertEquals(
            AuditProcessingResult.CREATED,
            service.process(event(secondId))
        );

        assertNotEquals(
            find(firstId).id,
            find(secondId).id
        );

        assertEquals(before + 2, repository.count());
    }

    @Test
    void shouldRejectNullEvent() {

        assertRejected(null);
    }

    @Test
    void shouldRejectMissingEventId() {

        assertRejected(event(null));
    }

    @Test
    void shouldRejectInvalidAuditMetadata() {

        UUID eventId = newEventId();

        assertRejected(new AuditEventParser.ParsedEvent(
            eventId,
            "UnknownEvent",
            "Appointment",
            1001L,
            "appointment.created",
            "carebridge-api",
            2001L
        ));

        assertRejected(new AuditEventParser.ParsedEvent(
            eventId,
            "AppointmentCreated",
            "UnknownAggregate",
            1001L,
            "appointment.created",
            "carebridge-api",
            2001L
        ));

        assertRejected(new AuditEventParser.ParsedEvent(
            eventId,
            "AppointmentCreated",
            "Appointment",
            1001L,
            "appointment.deleted",
            "carebridge-api",
            2001L
        ));

        assertRejected(new AuditEventParser.ParsedEvent(
            eventId,
            "AppointmentCreated",
            "Appointment",
            1001L,
            "appointment.created",
            "unknown-service",
            2001L
        ));
    }

    @Test
    void shouldRejectInvalidNumericIds() {

        UUID eventId = newEventId();

        for (Long invalidId : new Long[]{null, 0L, -1L}) {

            assertRejected(new AuditEventParser.ParsedEvent(
                eventId,
                "AppointmentCreated",
                "Appointment",
                invalidId,
                "appointment.created",
                "carebridge-api",
                2001L
            ));

            assertRejected(new AuditEventParser.ParsedEvent(
                eventId,
                "AppointmentCreated",
                "Appointment",
                1001L,
                "appointment.created",
                "carebridge-api",
                invalidId
            ));
        }
    }
}

package se.carebridge.audit.event;

import se.carebridge.audit.AuditEventEntity;
import se.carebridge.audit.AuditEventRepository;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventIdempotencyTest {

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
            UUID eventId,
            long aggregateId,
            long healthcareUnitId) {

        return new AuditEventParser.ParsedEvent(
            eventId,
            "AppointmentCreated",
            "Appointment",
            aggregateId,
            "appointment.created",
            "carebridge-api",
            healthcareUnitId
        );
    }

    private AuditEventParser.ParsedEvent event(
            UUID eventId) {

        return event(eventId, 1001L, 2001L);
    }

    private AuditEventEntity find(UUID eventId) {

        return repository.findByEventId(eventId)
            .orElseThrow();
    }

    private void register(UUID eventId) {

        assertEquals(
            AuditProcessingResult.CREATED,
            service.process(event(eventId))
        );
    }

    @Test
    void shouldHandleDuplicateEvent() {

        UUID eventId = newEventId();

        long before = repository.count();

        register(eventId);

        assertEquals(
            AuditProcessingResult.DUPLICATE,
            service.process(event(eventId))
        );

        assertEquals(before + 1, repository.count());
    }

    @Test
    void shouldHandleFiveIdenticalDeliveries() {

        UUID eventId = newEventId();

        long before = repository.count();

        register(eventId);

        for (int i = 0; i < 4; i++) {

            assertEquals(
                AuditProcessingResult.DUPLICATE,
                service.process(event(eventId))
            );
        }

        assertEquals(before + 1, repository.count());
    }

    @Test
    void shouldPreserveOriginalDatabaseId() {

        UUID eventId = newEventId();

        register(eventId);

        UUID originalId = find(eventId).id;

        assertEquals(
            AuditProcessingResult.DUPLICATE,
            service.process(event(eventId))
        );

        assertEquals(
            originalId,
            find(eventId).id
        );
    }

    @Test
    void shouldPreserveOriginalRecordedTimestamp() {

        UUID eventId = newEventId();

        register(eventId);

        Instant originalTimestamp =
            find(eventId).recordedAt;

        assertNotNull(originalTimestamp);

        assertEquals(
            AuditProcessingResult.DUPLICATE,
            service.process(event(eventId))
        );

        assertEquals(
            originalTimestamp,
            find(eventId).recordedAt
        );
    }

    @Test
    void shouldRejectConflictingAggregateId() {

        UUID eventId = newEventId();

        long before = repository.count();

        register(eventId);

        assertThrows(
            AuditEventConflictException.class,
            () -> service.process(
                event(eventId, 9999L, 2001L)
            )
        );

        assertEquals(before + 1, repository.count());

        assertEquals(
            1001L,
            find(eventId).aggregateId
        );
    }

    @Test
    void shouldRejectConflictingHealthcareUnitId() {

        UUID eventId = newEventId();

        long before = repository.count();

        register(eventId);

        assertThrows(
            AuditEventConflictException.class,
            () -> service.process(
                event(eventId, 1001L, 9999L)
            )
        );

        assertEquals(before + 1, repository.count());

        assertEquals(
            2001L,
            find(eventId).healthcareUnitId
        );
    }

    @Test
    void shouldPreserveOriginalRecordAfterConflict() {

        UUID eventId = newEventId();

        long before = repository.count();

        register(eventId);

        AuditEventEntity original = find(eventId);

        UUID originalId = original.id;
        Instant originalTimestamp = original.recordedAt;

        assertThrows(
            AuditEventConflictException.class,
            () -> service.process(
                event(eventId, 9999L, 8888L)
            )
        );

        AuditEventEntity saved = find(eventId);

        assertEquals(originalId, saved.id);
        assertEquals(eventId, saved.eventId);
        assertEquals("AppointmentCreated", saved.eventType);
        assertEquals("Appointment", saved.aggregateType);
        assertEquals(1001L, saved.aggregateId);
        assertEquals("appointment.created", saved.routingKey);
        assertEquals("carebridge-api", saved.sourceService);
        assertEquals(2001L, saved.healthcareUnitId);
        assertEquals(originalTimestamp, saved.recordedAt);

        assertEquals(before + 1, repository.count());
    }

    @Test
    void shouldContinueProcessingAfterConflict() {

        UUID firstId = newEventId();
        UUID secondId = newEventId();

        long before = repository.count();

        register(firstId);

        assertThrows(
            AuditEventConflictException.class,
            () -> service.process(
                event(firstId, 9999L, 2001L)
            )
        );

        assertEquals(
            AuditProcessingResult.DUPLICATE,
            service.process(event(firstId))
        );

        assertEquals(
            AuditProcessingResult.CREATED,
            service.process(event(secondId))
        );

        assertTrue(repository.existsByEventId(firstId));
        assertTrue(repository.existsByEventId(secondId));

        assertEquals(before + 2, repository.count());
    }
}

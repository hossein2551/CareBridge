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

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventConcurrencyTest {

    @Inject
    AuditEventProcessingService service;

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

    private final List<UUID> testEventIds =
        new ArrayList<>();

    private enum Outcome {
        CREATED,
        DUPLICATE,
        CONFLICT
    }

    private record Attempt(
        long aggregateId,
        Outcome outcome
    ) {}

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
                    DELETE FROM public.audit_events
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
            long aggregateId) {

        return new AuditEventParser.ParsedEvent(
            eventId,
            "AppointmentCreated",
            "Appointment",
            aggregateId,
            "appointment.created",
            "carebridge-api",
            2001L
        );
    }

    private List<Attempt> processConcurrently(
            List<AuditEventParser.ParsedEvent> events)
            throws Exception {

        int workers = events.size();

        ExecutorService executor =
            Executors.newFixedThreadPool(workers);

        CountDownLatch ready =
            new CountDownLatch(workers);

        CountDownLatch start =
            new CountDownLatch(1);

        List<Future<Attempt>> futures =
            new ArrayList<>();

        try {

            for (AuditEventParser.ParsedEvent event : events) {

                futures.add(executor.submit(() -> {

                    ready.countDown();

                    if (!start.await(15, TimeUnit.SECONDS)) {

                        throw new IllegalStateException(
                            "Concurrent start timed out"
                        );
                    }

                    try {

                        AuditProcessingResult result =
                            service.process(event);

                        Outcome outcome =
                            switch (result) {
                                case CREATED -> Outcome.CREATED;
                                case DUPLICATE -> Outcome.DUPLICATE;
                            };

                        return new Attempt(
                            event.aggregateId(),
                            outcome
                        );

                    } catch (AuditEventConflictException conflict) {

                        return new Attempt(
                            event.aggregateId(),
                            Outcome.CONFLICT
                        );
                    }
                }));
            }

            assertTrue(
                ready.await(15, TimeUnit.SECONDS),
                "Workers did not become ready"
            );

            start.countDown();

            List<Attempt> results = new ArrayList<>();

            for (Future<Attempt> future : futures) {

                results.add(
                    future.get(30, TimeUnit.SECONDS)
                );
            }

            return results;

        } finally {

            start.countDown();

            executor.shutdownNow();

            assertTrue(
                executor.awaitTermination(
                    30,
                    TimeUnit.SECONDS
                ),
                "Concurrent workers did not terminate"
            );
        }
    }

    private long countOutcome(
            List<Attempt> results,
            Outcome outcome) {

        return results.stream()
            .filter(result -> result.outcome() == outcome)
            .count();
    }

    @Test
    void shouldHandleFiveConcurrentIdenticalEvents()
            throws Exception {

        UUID eventId = newEventId();

        long before = repository.count();

        AuditEventParser.ParsedEvent event =
            event(eventId, 1001L);

        List<Attempt> results = processConcurrently(
            List.of(event, event, event, event, event)
        );

        assertEquals(
            5,
            results.size()
        );

        assertEquals(
            1L,
            countOutcome(results, Outcome.CREATED)
        );

        assertEquals(
            4L,
            countOutcome(results, Outcome.DUPLICATE)
        );

        assertEquals(
            0L,
            countOutcome(results, Outcome.CONFLICT)
        );

        assertEquals(
            before + 1,
            repository.count()
        );

        AuditEventEntity saved =
            repository.findByEventId(eventId)
                .orElseThrow();

        assertEquals(eventId, saved.eventId);
        assertEquals(1001L, saved.aggregateId);
        assertEquals(2001L, saved.healthcareUnitId);
        assertNotNull(saved.id);
        assertNotNull(saved.recordedAt);

        System.out.println(
            "Concurrent identical deliveries: 5"
        );

        System.out.println(
            "Created: 1, Duplicates: 4, Conflicts: 0"
        );

        System.out.println(
            "Single persisted audit event: VERIFIED"
        );
    }

    @Test
    void shouldHandleConcurrentConflictingEvents()
            throws Exception {

        UUID eventId = newEventId();

        long before = repository.count();

        List<Attempt> results = processConcurrently(
            List.of(
                event(eventId, 1001L),
                event(eventId, 9999L)
            )
        );

        assertEquals(
            2,
            results.size()
        );

        assertEquals(
            1L,
            countOutcome(results, Outcome.CREATED)
        );

        assertEquals(
            0L,
            countOutcome(results, Outcome.DUPLICATE)
        );

        assertEquals(
            1L,
            countOutcome(results, Outcome.CONFLICT)
        );

        Attempt winner = results.stream()
            .filter(result ->
                result.outcome() == Outcome.CREATED)
            .findFirst()
            .orElseThrow();

        Attempt rejected = results.stream()
            .filter(result ->
                result.outcome() == Outcome.CONFLICT)
            .findFirst()
            .orElseThrow();

        AuditEventEntity saved =
            repository.findByEventId(eventId)
                .orElseThrow();

        assertEquals(
            winner.aggregateId(),
            saved.aggregateId.longValue()
        );

        assertNotEquals(
            rejected.aggregateId(),
            saved.aggregateId.longValue()
        );

        assertEquals(eventId, saved.eventId);
        assertEquals(2001L, saved.healthcareUnitId);
        assertNotNull(saved.recordedAt);

        assertEquals(
            before + 1,
            repository.count()
        );

        assertEquals(
            AuditProcessingResult.DUPLICATE,
            service.process(
                event(eventId, winner.aggregateId())
            )
        );

        assertEquals(
            before + 1,
            repository.count()
        );

        System.out.println(
            "Concurrent conflicting deliveries: 2"
        );

        System.out.println(
            "Created: 1, Duplicates: 0, Conflicts: 1"
        );

        System.out.println(
            "Winning event metadata preserved: VERIFIED"
        );
    }
}

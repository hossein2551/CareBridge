package se.carebridge.audit.event;

import se.carebridge.audit.AuditEventEntity;
import se.carebridge.audit.AuditEventRepository;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventRollbackTest {

    @Inject
    AuditEventProcessingService service;

    @Inject
    AuditEventRepository repository;

    @Inject
    EntityManager entityManager;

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

    private void enableFailure(
            UUID eventId,
            String functionName,
            String triggerName) {

        QuarkusTransaction.requiringNew().run(() -> {

            verifyTestDatabase();

            entityManager.createNativeQuery("""
                CREATE FUNCTION public.%s()
                RETURNS trigger
                LANGUAGE plpgsql
                AS $failure$
                BEGIN
                    IF NEW.event_id = '%s'::uuid THEN
                        RAISE EXCEPTION
                            'Controlled audit database failure'
                            USING ERRCODE = 'P0001';
                    END IF;

                    RETURN NEW;
                END;
                $failure$
                """.formatted(functionName, eventId))
                .executeUpdate();

            entityManager.createNativeQuery("""
                CREATE TRIGGER %s
                AFTER INSERT ON public.audit_events
                FOR EACH ROW
                EXECUTE FUNCTION public.%s()
                """.formatted(triggerName, functionName))
                .executeUpdate();
        });
    }

    private void disableFailure(
            String functionName,
            String triggerName) {

        QuarkusTransaction.requiringNew().run(() -> {

            verifyTestDatabase();

            entityManager.createNativeQuery("""
                DROP TRIGGER IF EXISTS %s
                ON public.audit_events
                """.formatted(triggerName))
                .executeUpdate();

            entityManager.createNativeQuery("""
                DROP FUNCTION IF EXISTS public.%s()
                """.formatted(functionName))
                .executeUpdate();
        });
    }

    private void cleanupEvent(UUID eventId) {

        QuarkusTransaction.requiringNew().run(() -> {

            verifyTestDatabase();

            entityManager.createNativeQuery("""
                DELETE FROM public.audit_events
                WHERE event_id = :eventId
                """)
                .setParameter("eventId", eventId)
                .executeUpdate();
        });
    }

    private boolean containsSqlState(
            Throwable failure,
            String expectedState) {

        Throwable current = failure;

        while (current != null) {

            if (current instanceof SQLException sqlException) {

                if (expectedState.equals(
                        sqlException.getSQLState())) {
                    return true;
                }
            }

            current = current.getCause();
        }

        return false;
    }

    @Test
    void shouldRollbackAndRecoverAfterDatabaseFailure() {

        verifyTestDatabase();

        UUID eventId = UUID.randomUUID();

        String suffix = eventId.toString()
            .replace("-", "");

        String functionName =
            "it_failure_fn_" + suffix;

        String triggerName =
            "it_failure_trg_" + suffix;

        AuditEventParser.ParsedEvent event =
            new AuditEventParser.ParsedEvent(
                eventId,
                "AppointmentCreated",
                "Appointment",
                1001L,
                "appointment.created",
                "carebridge-api",
                2001L
            );

        long before = repository.count();

        try {

            enableFailure(
                eventId,
                functionName,
                triggerName
            );

            RuntimeException failure = assertThrows(
                RuntimeException.class,
                () -> service.process(event)
            );

            assertTrue(
                containsSqlState(failure, "P0001"),
                "Expected controlled PostgreSQL failure"
            );

            assertFalse(
                repository.existsByEventId(eventId)
            );

            assertEquals(
                before,
                repository.count()
            );

            disableFailure(
                functionName,
                triggerName
            );

            assertEquals(
                AuditProcessingResult.CREATED,
                service.process(event)
            );

            AuditEventEntity saved =
                repository.findByEventId(eventId)
                    .orElseThrow();

            UUID originalId = saved.id;
            Instant originalTimestamp = saved.recordedAt;

            assertNotNull(originalId);
            assertNotNull(originalTimestamp);

            assertEquals(eventId, saved.eventId);
            assertEquals(1001L, saved.aggregateId);
            assertEquals(2001L, saved.healthcareUnitId);
            assertEquals("AppointmentCreated", saved.eventType);
            assertEquals("Appointment", saved.aggregateType);
            assertEquals("appointment.created", saved.routingKey);
            assertEquals("carebridge-api", saved.sourceService);

            assertEquals(
                before + 1,
                repository.count()
            );

            assertEquals(
                AuditProcessingResult.DUPLICATE,
                service.process(event)
            );

            AuditEventEntity duplicate =
                repository.findByEventId(eventId)
                    .orElseThrow();

            assertEquals(originalId, duplicate.id);

            assertEquals(
                originalTimestamp,
                duplicate.recordedAt
            );

            assertEquals(
                before + 1,
                repository.count()
            );

            System.out.println(
                "Controlled database failure: VERIFIED"
            );

            System.out.println(
                "Rollback without remaining event: VERIFIED"
            );

            System.out.println(
                "Successful retry: VERIFIED"
            );

            System.out.println(
                "Duplicate protection after recovery: VERIFIED"
            );

        } finally {

            try {

                disableFailure(
                    functionName,
                    triggerName
                );

            } finally {

                cleanupEvent(eventId);
            }
        }
    }
}

package se.carebridge.notification;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationConstraintsTest {

    @Inject
    EntityManager entityManager;

    @Inject
    NotificationRepository repository;

    @BeforeEach
    void verifyDatabaseIsolation() {
        Object[] identity = (Object[]) entityManager
                .createNativeQuery(
                    "SELECT current_database(), current_user"
                )
                .getSingleResult();

        assertEquals(
            "carebridge_notification_test_db",
            identity[0]
        );

        assertEquals(
            "carebridge_notification_user",
            identity[1]
        );

        assertEquals(0L, repository.count());
    }

    private void insertNotification(
            UUID eventId,
            long appointmentId,
            long healthcareUnitId,
            String notificationType,
            String status,
            boolean processed) {

        entityManager.createNativeQuery("""
            INSERT INTO notifications (
                id,
                event_id,
                appointment_id,
                healthcare_unit_id,
                appointment_time,
                event_type,
                notification_type,
                status,
                processed_at
            )
            VALUES (
                :id,
                :eventId,
                :appointmentId,
                :healthcareUnitId,
                TIMESTAMP '2030-01-15 10:00:00',
                'AppointmentCreated',
                :notificationType,
                :status,
                CASE WHEN :processed
                    THEN CURRENT_TIMESTAMP
                    ELSE NULL
                END
            )
            """)
            .setParameter("id", UUID.randomUUID())
            .setParameter("eventId", eventId)
            .setParameter("appointmentId", appointmentId)
            .setParameter("healthcareUnitId", healthcareUnitId)
            .setParameter("notificationType", notificationType)
            .setParameter("status", status)
            .setParameter("processed", processed)
            .executeUpdate();
    }

    private void assertSqlState(
            Throwable failure,
            String expectedState,
            String... expectedConstraints) {

        Throwable cause = failure;

        while (cause != null) {
            if (cause instanceof SQLException sqlException) {
                assertEquals(
                    expectedState,
                    sqlException.getSQLState()
                );

                assertTrue(
                    java.util.Arrays.stream(expectedConstraints)
                        .anyMatch(sqlException.getMessage()::contains),
                    "Unexpected constraint: " + sqlException.getMessage()
                );

                return;
            }

            cause = cause.getCause();
        }

        fail("Expected PostgreSQL SQLException", failure);
    }

    private void assertRejected(
            Runnable operation,
            String expectedState,
            String... expectedConstraints) {

        RuntimeException failure = assertThrows(
            RuntimeException.class,
            () -> QuarkusTransaction.requiringNew()
                .run(operation)
        );

        assertSqlState(
            failure,
            expectedState,
            expectedConstraints
        );

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldRejectDuplicateEventId() {
        UUID eventId = UUID.randomUUID();

        assertRejected(() -> {
            insertNotification(
                eventId, 999001L, 999001L,
                "APPOINTMENT_CONFIRMATION",
                "PENDING", false
            );

            insertNotification(
                eventId, 999002L, 999001L,
                "APPOINTMENT_CONFIRMATION",
                "PENDING", false
            );
        }, "23505", "uq_notifications_event_id");
    }

    @Test
    void shouldRejectZeroAppointmentId() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), 0L, 999001L,
            "APPOINTMENT_CONFIRMATION",
            "PENDING", false
        ), "23514", "chk_notifications_appointment_id");
    }

    @Test
    void shouldRejectNegativeAppointmentId() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), -1L, 999001L,
            "APPOINTMENT_CONFIRMATION",
            "PENDING", false
        ), "23514", "chk_notifications_appointment_id");
    }

    @Test
    void shouldRejectZeroHealthcareUnitId() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), 999001L, 0L,
            "APPOINTMENT_CONFIRMATION",
            "PENDING", false
        ), "23514", "chk_notifications_healthcare_unit_id");
    }

    @Test
    void shouldRejectNegativeHealthcareUnitId() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), 999001L, -1L,
            "APPOINTMENT_CONFIRMATION",
            "PENDING", false
        ), "23514", "chk_notifications_healthcare_unit_id");
    }

    @Test
    void shouldRejectUnsupportedNotificationType() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), 999001L, 999001L,
            "UNKNOWN_TYPE",
            "PENDING", false
        ), "23514", "chk_notifications_type");
    }

    @Test
    void shouldRejectInvalidStatus() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), 999001L, 999001L,
            "APPOINTMENT_CONFIRMATION",
            "INVALID", false
        ), "23514", "chk_notifications_status", "chk_notifications_processed_at");
    }

    @Test
    void shouldRejectProcessedWithoutTimestamp() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), 999001L, 999001L,
            "APPOINTMENT_CONFIRMATION",
            "PROCESSED", false
        ), "23514", "chk_notifications_processed_at");
    }

    @Test
    void shouldRejectPendingWithProcessedTimestamp() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), 999001L, 999001L,
            "APPOINTMENT_CONFIRMATION",
            "PENDING", true
        ), "23514", "chk_notifications_processed_at");
    }

    @Test
    void shouldRejectFailedWithProcessedTimestamp() {
        assertRejected(() -> insertNotification(
            UUID.randomUUID(), 999001L, 999001L,
            "APPOINTMENT_CONFIRMATION",
            "FAILED", true
        ), "23514", "chk_notifications_processed_at");
    }
}

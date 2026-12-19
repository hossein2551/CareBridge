package se.carebridge.notification;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationTransactionTest {

    @Inject
    NotificationRepository repository;

    @Inject
    EntityManager entityManager;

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

    private NotificationEntity createNotification(
            UUID eventId,
            long appointmentId) {

        NotificationEntity notification =
                new NotificationEntity();

        notification.eventId = eventId;
        notification.appointmentId = appointmentId;
        notification.healthcareUnitId = 999001L;
        notification.appointmentTime =
                LocalDateTime.of(2030, 1, 15, 10, 0);

        notification.eventType = "AppointmentCreated";
        notification.notificationType =
                NotificationType.APPOINTMENT_CONFIRMATION;

        notification.status = NotificationStatus.PENDING;

        repository.persistAndFlush(notification);

        return notification;
    }

    private void cleanup(UUID eventId) {
        QuarkusTransaction.requiringNew().run(() -> {
            repository.delete("eventId", eventId);
        });
    }

    @Test
    void shouldCommitNotificationSuccessfully() {
        UUID eventId = UUID.randomUUID();

        try {
            QuarkusTransaction.requiringNew().run(() -> {
                createNotification(eventId, 999001L);
            });

            QuarkusTransaction.requiringNew().run(() -> {
                NotificationEntity stored = repository
                        .findByEventId(eventId)
                        .orElseThrow();

                assertEquals(999001L, stored.appointmentId);
                assertEquals(
                    NotificationStatus.PENDING,
                    stored.status
                );
            });
        } finally {
            cleanup(eventId);
        }

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldRollbackNotificationOnFailure() {
        UUID eventId = UUID.randomUUID();

        try {
            IllegalStateException failure = assertThrows(
                IllegalStateException.class,
                () -> QuarkusTransaction.requiringNew().run(() -> {
                    createNotification(eventId, 999002L);

                    assertTrue(
                        repository.existsByEventId(eventId)
                    );

                    throw new IllegalStateException(
                        "Simulated processing failure"
                    );
                })
            );

            assertEquals(
                "Simulated processing failure",
                failure.getMessage()
            );

            assertFalse(repository.existsByEventId(eventId));
            assertEquals(0L, repository.count());
        } finally {
            cleanup(eventId);
        }
    }

    @Test
    void shouldRollbackAllNotificationsInTransaction() {
        UUID firstEventId = UUID.randomUUID();
        UUID secondEventId = UUID.randomUUID();

        try {
            assertThrows(
                IllegalStateException.class,
                () -> QuarkusTransaction.requiringNew().run(() -> {
                    createNotification(firstEventId, 999003L);
                    createNotification(secondEventId, 999004L);

                    assertEquals(2L, repository.count());

                    throw new IllegalStateException(
                        "Simulated transaction failure"
                    );
                })
            );

            assertFalse(
                repository.existsByEventId(firstEventId)
            );

            assertFalse(
                repository.existsByEventId(secondEventId)
            );

            assertEquals(0L, repository.count());
        } finally {
            cleanup(firstEventId);
            cleanup(secondEventId);
        }
    }
}

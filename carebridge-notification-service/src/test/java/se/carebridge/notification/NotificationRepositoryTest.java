package se.carebridge.notification;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.TestTransaction;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationRepositoryTest {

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
            Long appointmentId,
            NotificationStatus status) {

        NotificationEntity notification =
                new NotificationEntity();

        notification.eventId = UUID.randomUUID();
        notification.appointmentId = appointmentId;
        notification.healthcareUnitId = 999001L;
        notification.appointmentTime =
                LocalDateTime.of(2030, 1, 15, 10, 0);

        notification.eventType = "AppointmentCreated";
        notification.notificationType =
                NotificationType.APPOINTMENT_CONFIRMATION;

        notification.status = status;

        if (status == NotificationStatus.PROCESSED) {
            notification.processedAt = Instant.now();
        }

        repository.persistAndFlush(notification);

        return notification;
    }

    @Test
    @TestTransaction
    void shouldPersistAndRetrieveNotification() {
        NotificationEntity notification =
                createNotification(
                    999001L,
                    NotificationStatus.PENDING
                );

        UUID id = notification.id;

        entityManager.clear();

        NotificationEntity stored =
                repository.findById(id);

        assertNotNull(stored);
        assertEquals(notification.eventId, stored.eventId);
        assertEquals(999001L, stored.appointmentId);
        assertEquals(999001L, stored.healthcareUnitId);
        assertEquals(
            notification.appointmentTime,
            stored.appointmentTime
        );
        assertEquals("AppointmentCreated", stored.eventType);
        assertEquals(
            NotificationType.APPOINTMENT_CONFIRMATION,
            stored.notificationType
        );
        assertEquals(
            NotificationStatus.PENDING,
            stored.status
        );
        assertNotNull(stored.createdAt);
        assertNull(stored.processedAt);
    }

    @Test
    @TestTransaction
    void shouldFindNotificationByEventId() {
        NotificationEntity notification =
                createNotification(
                    999002L,
                    NotificationStatus.PENDING
                );

        entityManager.clear();

        NotificationEntity found = repository
                .findByEventId(notification.eventId)
                .orElseThrow();

        assertEquals(notification.id, found.id);
    }

    @Test
    @TestTransaction
    void shouldReturnEmptyForUnknownEventId() {
        assertTrue(
            repository.findByEventId(UUID.randomUUID())
                .isEmpty()
        );
    }

    @Test
    @TestTransaction
    void shouldDetectExistingEventId() {
        NotificationEntity notification =
                createNotification(
                    999003L,
                    NotificationStatus.PENDING
                );

        assertTrue(
            repository.existsByEventId(notification.eventId)
        );

        assertFalse(
            repository.existsByEventId(UUID.randomUUID())
        );
    }

    @Test
    @TestTransaction
    void shouldFindNotificationsByAppointmentId() {
        createNotification(
            999004L,
            NotificationStatus.PENDING
        );

        createNotification(
            999004L,
            NotificationStatus.PROCESSED
        );

        createNotification(
            999005L,
            NotificationStatus.PENDING
        );

        entityManager.clear();

        List<NotificationEntity> results =
                repository.findByAppointmentId(999004L);

        assertEquals(2, results.size());

        assertTrue(
            results.stream().allMatch(
                notification ->
                    notification.appointmentId.equals(999004L)
            )
        );
    }

    @Test
    @TestTransaction
    void shouldReturnEmptyForUnknownAppointment() {
        assertTrue(
            repository.findByAppointmentId(999999L).isEmpty()
        );
    }

    @Test
    @TestTransaction
    void shouldCountNotificationsByStatus() {
        createNotification(
            999006L,
            NotificationStatus.PENDING
        );

        createNotification(
            999007L,
            NotificationStatus.PENDING
        );

        createNotification(
            999008L,
            NotificationStatus.PROCESSED
        );

        createNotification(
            999009L,
            NotificationStatus.FAILED
        );

        assertEquals(
            2L,
            repository.countByStatus(NotificationStatus.PENDING)
        );

        assertEquals(
            1L,
            repository.countByStatus(NotificationStatus.PROCESSED)
        );

        assertEquals(
            1L,
            repository.countByStatus(NotificationStatus.FAILED)
        );
    }

    @Test
    void shouldRejectInvalidRepositoryArguments() {
        assertThrows(
            NullPointerException.class,
            () -> repository.findByEventId(null)
        );

        assertThrows(
            NullPointerException.class,
            () -> repository.existsByEventId(null)
        );

        assertThrows(
            NullPointerException.class,
            () -> repository.findByAppointmentId(null)
        );

        assertThrows(
            IllegalArgumentException.class,
            () -> repository.findByAppointmentId(0L)
        );

        assertThrows(
            IllegalArgumentException.class,
            () -> repository.findByAppointmentId(-1L)
        );

        assertThrows(
            NullPointerException.class,
            () -> repository.countByStatus(null)
        );
    }
}

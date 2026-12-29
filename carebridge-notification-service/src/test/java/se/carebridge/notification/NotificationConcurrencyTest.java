package se.carebridge.notification;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationConcurrencyTest {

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

    private void createNotification(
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
    }

    private boolean isDuplicateEventFailure(Throwable failure) {
        Throwable cause = failure;

        while (cause != null) {
            if (cause instanceof SQLException sqlException) {
                return "23505".equals(sqlException.getSQLState())
                    && sqlException.getMessage()
                        .contains("uq_notifications_event_id");
            }

            cause = cause.getCause();
        }

        return false;
    }

    private boolean attemptInsert(
            UUID eventId,
            long appointmentId,
            CountDownLatch ready,
            CountDownLatch start) {

        try {
            QuarkusTransaction.requiringNew()
                .timeout(20)
                .run(() -> {
                    ready.countDown();

                    try {
                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException(
                                "Start signal timed out"
                            );
                        }
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();

                        throw new IllegalStateException(
                            "Worker interrupted",
                            exception
                        );
                    }

                    createNotification(eventId, appointmentId);
                });

            return true;

        } catch (RuntimeException failure) {
            if (isDuplicateEventFailure(failure)) {
                return false;
            }

            throw failure;
        }
    }

    private void cleanup(UUID eventId) {
        QuarkusTransaction.requiringNew().run(() -> {
            repository.delete("eventId", eventId);
        });
    }

    @Test
    void shouldPreventConcurrentDuplicateNotifications()
            throws Exception {

        UUID eventId = UUID.randomUUID();

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<Boolean> first = executor.submit(
                () -> attemptInsert(
                    eventId, 999001L, ready, start
                )
            );

            Future<Boolean> second = executor.submit(
                () -> attemptInsert(
                    eventId, 999002L, ready, start
                )
            );

            assertTrue(
                ready.await(10, TimeUnit.SECONDS),
                "Both transactions must be ready"
            );

            start.countDown();

            boolean firstSucceeded =
                    first.get(30, TimeUnit.SECONDS);

            boolean secondSucceeded =
                    second.get(30, TimeUnit.SECONDS);

            assertNotEquals(
                firstSucceeded,
                secondSucceeded,
                "Exactly one transaction must succeed"
            );

            QuarkusTransaction.requiringNew().run(() -> {
                assertEquals(
                    1L,
                    repository.count("eventId", eventId)
                );

                assertEquals(1L, repository.count());
            });

        } finally {
            start.countDown();
            executor.shutdownNow();

            assertTrue(
                executor.awaitTermination(
                    30, TimeUnit.SECONDS
                ),
                "Worker threads must terminate before cleanup"
            );

            cleanup(eventId);
        }

        assertEquals(0L, repository.count());
    }
}

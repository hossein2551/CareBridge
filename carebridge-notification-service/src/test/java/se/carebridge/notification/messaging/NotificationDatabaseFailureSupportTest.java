package se.carebridge.notification.messaging;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import se.carebridge.notification.NotificationRepository;
import se.carebridge.notification.NotificationProcessingService;
import se.carebridge.notification.NotificationProcessingResult;
import se.carebridge.notification.event.AppointmentCreatedEvent;
import se.carebridge.notification.event.AppointmentEventParser.ParsedEvent;

import java.time.LocalDateTime;
import java.sql.SQLException;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationDatabaseFailureSupportTest {

    @Inject
    EntityManager entityManager;

    @Inject
    NotificationRepository repository;

    @Inject
    NotificationProcessingService processingService;

    private ParsedEvent createEvent(UUID eventId) {

        return new ParsedEvent(
            eventId,
            new AppointmentCreatedEvent(
                999001L,
                999002L,
                LocalDateTime.of(
                    2030, 1, 15, 10, 0
                ),
                "SCHEDULED"
            )
        );
    }

    private boolean exists(UUID eventId) {

        return QuarkusTransaction.requiringNew()
            .call(() ->
                repository.existsByEventId(eventId)
            );
    }

    private boolean containsSqlState(
            Throwable exception,
            String expectedState) {

        Throwable current = exception;

        while (current != null) {

            if (current instanceof SQLException sql
                && expectedState.equals(sql.getSQLState())) {

                return true;
            }

            current = current.getCause();
        }

        return false;
    }

    @Test
    void shouldRejectOnlyTargetEventAndRecoverAfterRemoval() {

        QuarkusTransaction.requiringNew().run(() -> {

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
        });

        UUID failingEventId = UUID.randomUUID();
        UUID unaffectedEventId = UUID.randomUUID();

        var support = new NotificationDatabaseFailureSupport(
            entityManager,
            failingEventId
        );

        try {

            support.enableFailure();

            RuntimeException failure = assertThrows(
                RuntimeException.class,
                () -> processingService.process(
                    createEvent(failingEventId)
                )
            );

            assertTrue(
                containsSqlState(failure, "P0001"),
                "Expected controlled PostgreSQL error"
            );

            assertFalse(exists(failingEventId));

            System.out.println(
                "Controlled PostgreSQL error verified"
            );

            System.out.println(
                "Failed transaction left no notification"
            );

            assertEquals(
                NotificationProcessingResult.CREATED,
                processingService.process(
                    createEvent(unaffectedEventId)
                )
            );

            assertTrue(exists(unaffectedEventId));

            System.out.println(
                "Unrelated event processed successfully"
            );

            support.disableFailure();

            assertEquals(
                NotificationProcessingResult.CREATED,
                processingService.process(
                    createEvent(failingEventId)
                )
            );

            assertTrue(exists(failingEventId));

            System.out.println(
                "Previously failed event processed successfully"
            );

        } finally {

            try {

                support.disableFailure();

            } finally {

                QuarkusTransaction.requiringNew().run(() -> {

                    repository.delete(
                        "eventId",
                        failingEventId
                    );

                    repository.delete(
                        "eventId",
                        unaffectedEventId
                    );
                });
            }
        }

        QuarkusTransaction.requiringNew().run(() -> {

            assertEquals(0L, repository.count());

            System.out.println(
                "Test database cleanup verified"
            );
        });
    }
}
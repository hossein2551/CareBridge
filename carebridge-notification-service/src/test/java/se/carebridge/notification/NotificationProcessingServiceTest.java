package se.carebridge.notification;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.narayana.jta.QuarkusTransaction;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import se.carebridge.notification.event.AppointmentCreatedEvent;
import se.carebridge.notification.event.AppointmentEventParser.ParsedEvent;
import se.carebridge.notification.event.InvalidEventException;

import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class NotificationProcessingServiceTest {

    @Inject
    NotificationProcessingService service;

    @Inject
    NotificationRepository repository;

    @Inject
    EntityManager entityManager;

    private UUID eventId;

    private static final LocalDateTime APPOINTMENT_TIME =
        LocalDateTime.of(2030, 1, 15, 10, 0);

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

        eventId = UUID.randomUUID();
    }

    @AfterEach
    void cleanup() {

        if (eventId != null) {
            QuarkusTransaction.requiringNew().run(() -> {
                repository.delete("eventId", eventId);
            });
        }
    }

    private ParsedEvent event(
            Long appointmentId,
            Long healthcareUnitId,
            LocalDateTime appointmentTime,
            String status) {

        return new ParsedEvent(
            eventId,
            new AppointmentCreatedEvent(
                appointmentId,
                healthcareUnitId,
                appointmentTime,
                status
            )
        );
    }

    private ParsedEvent validEvent() {

        return event(
            999001L,
            999002L,
            APPOINTMENT_TIME,
            "SCHEDULED"
        );
    }

    @Test
    void shouldCreateNotification() {

        assertEquals(
            NotificationProcessingResult.CREATED,
            service.process(validEvent())
        );

        QuarkusTransaction.requiringNew().run(() -> {

            NotificationEntity notification = repository
                .findByEventId(eventId)
                .orElseThrow();

            assertNotNull(notification.id);
            assertEquals(eventId, notification.eventId);
            assertEquals(999001L, notification.appointmentId);
            assertEquals(999002L, notification.healthcareUnitId);
            assertEquals(
                APPOINTMENT_TIME,
                notification.appointmentTime
            );
            assertEquals(
                "AppointmentCreated",
                notification.eventType
            );
            assertEquals(
                NotificationType.APPOINTMENT_CONFIRMATION,
                notification.notificationType
            );
            assertEquals(
                NotificationStatus.PROCESSED,
                notification.status
            );
            assertNotNull(notification.createdAt);
            assertNotNull(notification.processedAt);
            assertEquals(1L, repository.count());
        });
    }

    @Test
    void shouldHandleDuplicateEvent() {

        assertEquals(
            NotificationProcessingResult.CREATED,
            service.process(validEvent())
        );

        assertEquals(
            NotificationProcessingResult.DUPLICATE,
            service.process(validEvent())
        );

        assertEquals(1L, repository.count());
    }

    @Test
    void shouldNotModifyExistingNotificationOnDuplicate() {

        service.process(validEvent());

        NotificationEntity original = repository
            .findByEventId(eventId)
            .orElseThrow();

        service.process(validEvent());

        NotificationEntity duplicate = repository
            .findByEventId(eventId)
            .orElseThrow();

        assertEquals(original.id, duplicate.id);
        assertEquals(original.createdAt, duplicate.createdAt);
        assertEquals(original.processedAt, duplicate.processedAt);
        assertEquals(1L, repository.count());
    }

    @Test
    void shouldRejectConflictingAppointmentId() {

        service.process(validEvent());

        assertThrows(
            EventConflictException.class,
            () -> service.process(event(
                999003L,
                999002L,
                APPOINTMENT_TIME,
                "SCHEDULED"
            ))
        );

        assertEquals(1L, repository.count());

        assertEquals(
            999001L,
            repository.findByEventId(eventId)
                .orElseThrow().appointmentId
        );
    }

    @Test
    void shouldRejectConflictingHealthcareUnitId() {

        service.process(validEvent());

        assertThrows(
            EventConflictException.class,
            () -> service.process(event(
                999001L,
                999003L,
                APPOINTMENT_TIME,
                "SCHEDULED"
            ))
        );

        assertEquals(1L, repository.count());
    }

    @Test
    void shouldRejectConflictingAppointmentTime() {

        service.process(validEvent());

        assertThrows(
            EventConflictException.class,
            () -> service.process(event(
                999001L,
                999002L,
                APPOINTMENT_TIME.plusHours(1),
                "SCHEDULED"
            ))
        );

        assertEquals(1L, repository.count());
    }

    @Test
    void shouldRejectNullEvent() {

        assertThrows(
            InvalidEventException.class,
            () -> service.process(null)
        );

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldRejectMissingEventId() {

        assertThrows(
            InvalidEventException.class,
            () -> service.process(
                new ParsedEvent(null, validEvent().event())
            )
        );

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldRejectMissingPayload() {

        assertThrows(
            InvalidEventException.class,
            () -> service.process(
                new ParsedEvent(eventId, null)
            )
        );

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldRejectInvalidAppointmentId() {

        assertThrows(
            InvalidEventException.class,
            () -> service.process(event(
                -1L,
                999002L,
                APPOINTMENT_TIME,
                "SCHEDULED"
            ))
        );

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldRejectInvalidStatus() {

        assertThrows(
            InvalidEventException.class,
            () -> service.process(event(
                999001L,
                999002L,
                APPOINTMENT_TIME,
                "CANCELLED"
            ))
        );

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldRejectUnsupportedTimePrecision() {

        assertThrows(
            InvalidEventException.class,
            () -> service.process(event(
                999001L,
                999002L,
                APPOINTMENT_TIME.plusNanos(123),
                "SCHEDULED"
            ))
        );

        assertEquals(0L, repository.count());
    }

    @Test
    void shouldPreserveMicrosecondPrecision() {

        LocalDateTime preciseTime =
            APPOINTMENT_TIME.plusNanos(123456000);

        ParsedEvent preciseEvent = event(
            999001L,
            999002L,
            preciseTime,
            "SCHEDULED"
        );

        assertEquals(
            NotificationProcessingResult.CREATED,
            service.process(preciseEvent)
        );

        assertEquals(
            NotificationProcessingResult.DUPLICATE,
            service.process(preciseEvent)
        );

        assertEquals(
            preciseTime,
            repository.findByEventId(eventId)
                .orElseThrow().appointmentTime
        );

        assertEquals(1L, repository.count());
    }
}

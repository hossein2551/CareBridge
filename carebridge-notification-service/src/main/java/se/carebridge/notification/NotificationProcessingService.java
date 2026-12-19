package se.carebridge.notification;

import se.carebridge.notification.event.AppointmentCreatedEvent;
import se.carebridge.notification.event.AppointmentEventParser.ParsedEvent;
import se.carebridge.notification.event.InvalidEventException;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;
import jakarta.transaction.Transactional;
import jakarta.validation.Validator;

import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;

@ApplicationScoped
public class NotificationProcessingService {

    @Inject
    EntityManager entityManager;

    @Inject
    NotificationRepository repository;

    @Inject
    Validator validator;

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public NotificationProcessingResult process(
            ParsedEvent parsedEvent) {

        if (parsedEvent == null
                || parsedEvent.eventId() == null
                || parsedEvent.event() == null) {
            throw new InvalidEventException(
                "Valid event is required"
            );
        }

        UUID eventId = parsedEvent.eventId();
        AppointmentCreatedEvent event = parsedEvent.event();

        if (!validator.validate(event).isEmpty()) {
            throw new InvalidEventException(
                "Invalid appointment event"
            );
        }

        var appointmentTime = event.appointmentTime();

        if (!appointmentTime.equals(
                appointmentTime.truncatedTo(ChronoUnit.MICROS))) {
            throw new InvalidEventException(
                "Appointment time exceeds database precision"
            );
        }

        int inserted = entityManager.createNativeQuery("""
            INSERT INTO notifications (
                id,
                event_id,
                appointment_id,
                healthcare_unit_id,
                appointment_time,
                event_type,
                notification_type,
                status,
                created_at,
                processed_at
            )
            VALUES (
                :id,
                :eventId,
                :appointmentId,
                :healthcareUnitId,
                :appointmentTime,
                'AppointmentCreated',
                'APPOINTMENT_CONFIRMATION',
                'PROCESSED',
                CURRENT_TIMESTAMP,
                CURRENT_TIMESTAMP
            )
            ON CONFLICT (event_id) DO NOTHING
            """)
            .setParameter("id", UUID.randomUUID())
            .setParameter("eventId", eventId)
            .setParameter("appointmentId", event.appointmentId())
            .setParameter("healthcareUnitId", event.healthcareUnitId())
            .setParameter("appointmentTime", appointmentTime)
            .executeUpdate();

        if (inserted == 1) {
            return NotificationProcessingResult.CREATED;
        }

        NotificationEntity existing = repository
            .findByEventId(eventId)
            .orElseThrow(() -> new IllegalStateException(
                "Conflicting event could not be retrieved"
            ));

        boolean sameEvent =
            Objects.equals(
                existing.appointmentId,
                event.appointmentId()
            )
            && Objects.equals(
                existing.healthcareUnitId,
                event.healthcareUnitId()
            )
            && Objects.equals(
                existing.appointmentTime,
                appointmentTime
            )
            && "AppointmentCreated".equals(existing.eventType)
            && existing.notificationType
                == NotificationType.APPOINTMENT_CONFIRMATION;

        if (!sameEvent) {
            throw new EventConflictException(
                "Event ID already exists with different content"
            );
        }

        if (existing.status != NotificationStatus.PROCESSED
                || existing.processedAt == null) {
            throw new IllegalStateException(
                "Existing notification is not fully processed"
            );
        }

        return NotificationProcessingResult.DUPLICATE;
    }
}

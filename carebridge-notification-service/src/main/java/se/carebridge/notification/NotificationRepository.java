package se.carebridge.notification;

import io.quarkus.hibernate.orm.panache.PanacheRepositoryBase;
import jakarta.enterprise.context.ApplicationScoped;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@ApplicationScoped
public class NotificationRepository
        implements PanacheRepositoryBase<NotificationEntity, UUID> {

    public Optional<NotificationEntity> findByEventId(UUID eventId) {
        Objects.requireNonNull(eventId, "eventId must not be null");

        return find("eventId", eventId).firstResultOptional();
    }

    public boolean existsByEventId(UUID eventId) {
        Objects.requireNonNull(eventId, "eventId must not be null");

        return count("eventId", eventId) > 0;
    }

    public List<NotificationEntity> findByAppointmentId(Long appointmentId) {
        Objects.requireNonNull(
            appointmentId,
            "appointmentId must not be null"
        );

        if (appointmentId <= 0) {
            throw new IllegalArgumentException(
                "appointmentId must be positive"
            );
        }

        return list(
            "appointmentId = ?1 ORDER BY createdAt DESC, id DESC",
            appointmentId
        );
    }

    public long countByStatus(NotificationStatus status) {
        Objects.requireNonNull(status, "status must not be null");

        return count("status", status);
    }
}

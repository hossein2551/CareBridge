package se.carebridge.notification;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "notifications")
public class NotificationEntity extends PanacheEntityBase {

    @Id
    public UUID id = UUID.randomUUID();

    @Column(name = "event_id", nullable = false, unique = true)
    public UUID eventId;

    @Column(name = "appointment_id", nullable = false)
    public Long appointmentId;

    @Column(name = "healthcare_unit_id", nullable = false)
    public Long healthcareUnitId;

    @Column(name = "appointment_time", nullable = false)
    public LocalDateTime appointmentTime;

    @Column(name = "event_type", nullable = false, length = 100)
    public String eventType;

    @Enumerated(EnumType.STRING)
    @Column(name = "notification_type", nullable = false, length = 50)
    public NotificationType notificationType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    public NotificationStatus status = NotificationStatus.PENDING;

    @Column(name = "created_at", nullable = false)
    public Instant createdAt = Instant.now();

    @Column(name = "processed_at")
    public Instant processedAt;
}

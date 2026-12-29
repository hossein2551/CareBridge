package se.carebridge.audit;

import io.quarkus.hibernate.orm.panache.PanacheEntityBase;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;

import java.time.Instant;
import java.util.UUID;

@Entity
@Immutable
@Table(name = "audit_events")
public class AuditEventEntity extends PanacheEntityBase {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    public UUID id = UUID.randomUUID();

    @Column(
        name = "event_id",
        nullable = false,
        unique = true,
        updatable = false
    )
    public UUID eventId;

    @Column(
        name = "event_type",
        nullable = false,
        length = 100,
        updatable = false
    )
    public String eventType;

    @Column(
        name = "aggregate_type",
        nullable = false,
        length = 100,
        updatable = false
    )
    public String aggregateType;

    @Column(
        name = "aggregate_id",
        nullable = false,
        updatable = false
    )
    public Long aggregateId;

    @Column(
        name = "routing_key",
        nullable = false,
        length = 150,
        updatable = false
    )
    public String routingKey;

    @Column(
        name = "source_service",
        nullable = false,
        length = 100,
        updatable = false
    )
    public String sourceService;

    @Column(
        name = "healthcare_unit_id",
        nullable = false,
        updatable = false
    )
    public Long healthcareUnitId;

    @Column(
        name = "recorded_at",
        nullable = false,
        insertable = false,
        updatable = false
    )
    public Instant recordedAt;
}

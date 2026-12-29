CREATE TABLE audit_events (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    aggregate_type VARCHAR(100) NOT NULL,
    aggregate_id BIGINT NOT NULL,
    routing_key VARCHAR(150) NOT NULL,
    source_service VARCHAR(100) NOT NULL,
    healthcare_unit_id BIGINT NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uq_audit_events_event_id
        UNIQUE (event_id),

    CONSTRAINT chk_audit_events_aggregate_id
        CHECK (aggregate_id > 0),

    CONSTRAINT chk_audit_events_healthcare_unit_id
        CHECK (healthcare_unit_id > 0),

    CONSTRAINT chk_audit_events_event_type
        CHECK (length(btrim(event_type)) > 0),

    CONSTRAINT chk_audit_events_aggregate_type
        CHECK (length(btrim(aggregate_type)) > 0),

    CONSTRAINT chk_audit_events_routing_key
        CHECK (length(btrim(routing_key)) > 0),

    CONSTRAINT chk_audit_events_source_service
        CHECK (length(btrim(source_service)) > 0)
);

CREATE INDEX idx_audit_events_aggregate
    ON audit_events (aggregate_type, aggregate_id);

CREATE INDEX idx_audit_events_event_type_recorded_at
    ON audit_events (event_type, recorded_at DESC);

CREATE INDEX idx_audit_events_healthcare_unit_recorded_at
    ON audit_events (healthcare_unit_id, recorded_at DESC);

CREATE INDEX idx_audit_events_recorded_at
    ON audit_events (recorded_at DESC, id DESC);

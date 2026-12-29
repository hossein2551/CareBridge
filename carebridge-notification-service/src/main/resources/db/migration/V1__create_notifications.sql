CREATE TABLE notifications (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL,
    appointment_id BIGINT NOT NULL,
    healthcare_unit_id BIGINT NOT NULL,
    appointment_time TIMESTAMP NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    notification_type VARCHAR(50) NOT NULL,
    status VARCHAR(20) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMPTZ,

    CONSTRAINT uq_notifications_event_id
        UNIQUE (event_id),

    CONSTRAINT chk_notifications_appointment_id
        CHECK (appointment_id > 0),

    CONSTRAINT chk_notifications_healthcare_unit_id
        CHECK (healthcare_unit_id > 0),

    CONSTRAINT chk_notifications_type
        CHECK (notification_type IN ('APPOINTMENT_CONFIRMATION')),

    CONSTRAINT chk_notifications_status
        CHECK (status IN ('PENDING', 'PROCESSED', 'FAILED')),

    CONSTRAINT chk_notifications_processed_at
        CHECK (
            (status = 'PROCESSED' AND processed_at IS NOT NULL)
            OR
            (status IN ('PENDING', 'FAILED') AND processed_at IS NULL)
        )
);

CREATE INDEX idx_notifications_appointment_id
    ON notifications (appointment_id);

CREATE INDEX idx_notifications_status_created_at
    ON notifications (status, created_at);

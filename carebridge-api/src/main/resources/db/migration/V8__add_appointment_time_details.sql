ALTER TABLE appointments
    ADD COLUMN appointment_end_time TIMESTAMP,
    ADD COLUMN appointment_time_zone VARCHAR(100);

ALTER TABLE appointments
    ADD CONSTRAINT chk_appointments_time_details
    CHECK (
        (
            appointment_end_time IS NULL
            AND appointment_time_zone IS NULL
        )
        OR
        (
            appointment_end_time IS NOT NULL
            AND appointment_time_zone IS NOT NULL
            AND appointment_end_time > appointment_time
        )
    );

CREATE EXTENSION IF NOT EXISTS btree_gist;

ALTER TABLE appointments
    ADD CONSTRAINT ex_appointments_scheduled_unit_overlap
    EXCLUDE USING gist (
        healthcare_unit_id WITH =,
        (
            tsrange(
                appointment_time,
                COALESCE(
                    appointment_end_time,
                    appointment_time
                ),
                CASE
                    WHEN appointment_end_time IS NULL THEN '[]'
                    ELSE '[)'
                END
            )
        ) WITH &&
    )
    WHERE (status = 'SCHEDULED');

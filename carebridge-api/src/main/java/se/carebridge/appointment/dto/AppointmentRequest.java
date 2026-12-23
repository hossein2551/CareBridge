package se.carebridge.appointment.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;

public record AppointmentRequest(
    @NotNull Long patientId,
    @NotNull Long healthcareUnitId,
    @NotNull @Future LocalDateTime appointmentTime,
    LocalDateTime appointmentEndTime,
    @Size(max = 100) String appointmentTimeZone
) {
    public AppointmentRequest(
            Long patientId,
            Long healthcareUnitId,
            LocalDateTime appointmentTime) {
        this(patientId, healthcareUnitId, appointmentTime, null, null);
    }
}

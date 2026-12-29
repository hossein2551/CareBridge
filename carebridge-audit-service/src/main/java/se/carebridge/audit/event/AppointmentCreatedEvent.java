package se.carebridge.audit.event;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;

import java.time.LocalDateTime;

public record AppointmentCreatedEvent(

    @NotNull
    @Positive
    Long appointmentId,

    @NotNull
    @Positive
    Long healthcareUnitId,

    @NotNull
    LocalDateTime appointmentTime,

    @NotBlank
    @Pattern(regexp = "SCHEDULED")
    String status

) {
}

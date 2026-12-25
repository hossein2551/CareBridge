package se.carebridge.notification.event;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

import java.time.LocalDateTime;

@com.fasterxml.jackson.annotation.JsonIgnoreProperties(ignoreUnknown = true)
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

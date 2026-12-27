package se.carebridge.fhir;

import org.junit.jupiter.api.Test;
import org.hl7.fhir.r4.model.Appointment;

import se.carebridge.appointment.AppointmentStatus;
import se.carebridge.appointment.dto.AppointmentResponse;

import jakarta.ws.rs.WebApplicationException;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class FhirAppointmentMapperTest {

    private final FhirMapper mapper = new FhirMapper();

    private AppointmentResponse appointment(
            AppointmentStatus status, int month) {

        var start = LocalDateTime.of(
            2027, month, 15, 10, 0);

        return new AppointmentResponse(
            1L, 2L, 3L, start, status,
            start.plusMinutes(30), "Europe/Stockholm");
    }

    @Test
    void mapsScheduledAppointment() {
        var result = mapper.toAppointmentResource(
            appointment(AppointmentStatus.SCHEDULED, 1));

        assertEquals("Appointment", result.fhirType());
        assertEquals("1", result.getIdElement().getIdPart());

        assertEquals(
            Appointment.AppointmentStatus.BOOKED,
            result.getStatus());

        assertEquals("2027-01-15T09:00:00Z",
            result.getStart().toInstant().toString());

        assertEquals("2027-01-15T09:30:00Z",
            result.getEnd().toInstant().toString());
    }

    @Test
    void handlesSummerTime() {
        var result = mapper.toAppointmentResource(
            appointment(AppointmentStatus.SCHEDULED, 7));

        assertEquals("2027-07-15T08:00:00Z",
            result.getStart().toInstant().toString());

        assertEquals("2027-07-15T08:30:00Z",
            result.getEnd().toInstant().toString());
    }

    @Test
    void mapsCompletedAppointment() {
        assertEquals(
            Appointment.AppointmentStatus.FULFILLED,
            mapper.toAppointmentResource(
                appointment(AppointmentStatus.COMPLETED, 1))
                .getStatus());
    }

    @Test
    void mapsCancelledAppointment() {
        assertEquals(
            Appointment.AppointmentStatus.CANCELLED,
            mapper.toAppointmentResource(
                appointment(AppointmentStatus.CANCELLED, 1))
                .getStatus());
    }

    @Test
    void rejectsLegacyAppointmentWithoutTimeDetails() {
        var legacy = new AppointmentResponse(
            1L, 2L, 3L,
            LocalDateTime.of(2027, 1, 15, 10, 0),
            AppointmentStatus.SCHEDULED);

        var error = assertThrows(
            WebApplicationException.class,
            () -> mapper.toAppointmentResource(legacy));

        assertEquals(422, error.getResponse().getStatus());
    }
}

package se.carebridge.fhir;

import org.junit.jupiter.api.Test;
import se.carebridge.appointment.AppointmentStatus;
import se.carebridge.appointment.dto.AppointmentResponse;
import jakarta.ws.rs.WebApplicationException;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

class FhirAppointmentMapperTest {

    private final FhirMapper mapper = new FhirMapper();

    private AppointmentResponse appointment(
            AppointmentStatus status, int month) {

        var start = LocalDateTime.of(2027, month, 15, 10, 0);

        return new AppointmentResponse(
            1L, 2L, 3L, start, status,
            start.plusMinutes(30), "Europe/Stockholm"
        );
    }

    @Test
    void mapsScheduledAppointment() {
        var result = mapper.toAppointment(
            appointment(AppointmentStatus.SCHEDULED, 1)
        );

        assertEquals("Appointment", result.get("resourceType"));
        assertEquals("1", result.get("id"));
        assertEquals("booked", result.get("status"));
        assertEquals("2027-01-15T09:00:00Z", result.get("start"));
        assertEquals("2027-01-15T09:30:00Z", result.get("end"));
    }

    @Test
    void handlesSummerTime() {
        var result = mapper.toAppointment(
            appointment(AppointmentStatus.SCHEDULED, 7)
        );

        assertEquals("2027-07-15T08:00:00Z", result.get("start"));
        assertEquals("2027-07-15T08:30:00Z", result.get("end"));
    }

    @Test
    void mapsCompletedAppointment() {
        assertEquals("fulfilled", mapper.toAppointment(
            appointment(AppointmentStatus.COMPLETED, 1)
        ).get("status"));
    }

    @Test
    void mapsCancelledAppointment() {
        assertEquals("cancelled", mapper.toAppointment(
            appointment(AppointmentStatus.CANCELLED, 1)
        ).get("status"));
    }

    @Test
    void rejectsLegacyAppointmentWithoutTimeDetails() {
        var legacy = new AppointmentResponse(
            1L, 2L, 3L,
            LocalDateTime.of(2027, 1, 15, 10, 0),
            AppointmentStatus.SCHEDULED
        );

        var error = assertThrows(
            WebApplicationException.class,
            () -> mapper.toAppointment(legacy)
        );

        assertEquals(422, error.getResponse().getStatus());
    }
}

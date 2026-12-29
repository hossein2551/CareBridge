package se.carebridge.fhir;

import ca.uhn.fhir.context.FhirContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.hl7.fhir.r4.model.Appointment;
import org.junit.jupiter.api.Test;

import se.carebridge.appointment.AppointmentStatus;
import se.carebridge.appointment.dto.AppointmentResponse;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.Instant;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;

class FhirSharedContractTest {

    private final ObjectMapper json = new ObjectMapper();
    private final FhirMapper mapper = new FhirMapper();

    private static Path findContract() {
        Path directory = Path.of("").toAbsolutePath();

        while (directory != null) {
            Path candidate = directory.resolve(
                "contracts/fhir/appointment-transformation-v1.json");

            if (Files.isRegularFile(candidate)) {
                return candidate;
            }

            directory = directory.getParent();
        }

        throw new IllegalStateException(
            "Shared FHIR contract not found");
    }

    private JsonNode fixture() throws Exception {
        return json.readTree(Files.readString(findContract()));
    }

    @Test
    void javaTransformationMatchesSharedContract() throws Exception {

        var fixture = fixture();
        var event = fixture.get("event");

        var zone = ZoneId.of("Europe/Stockholm");

        var appointment = new AppointmentResponse(
            event.get("appointmentId").asLong(),
            event.get("patientId").asLong(),
            event.get("healthcareUnitId").asLong(),
            LocalDateTime.parse(
                event.get("appointmentTime").asText()),
            AppointmentStatus.SCHEDULED,
            LocalDateTime.ofInstant(
                Instant.parse(
                    event.get("appointmentEndUtc").asText()),
                zone),
            zone.getId());

        var resource = mapper.toAppointmentResource(appointment);

        var actual = json.readTree(mapper.toJson(resource));

        assertEquals(fixture.get("expectedResource"), actual);

        var result = new FhirValidationService().validate(resource);

        assertTrue(result.isSuccessful(),
            () -> result.getMessages().toString());
    }

    @Test
    void sharedResourceConformsToFhirProfile() throws Exception {

        var expected = fixture().get("expectedResource");

        var resource = FhirContext.forR4Cached()
            .newJsonParser()
            .parseResource(Appointment.class, expected.toString());

        var result = new FhirValidationService().validate(resource);

        assertTrue(result.isSuccessful(),
            () -> result.getMessages().toString());
    }
}
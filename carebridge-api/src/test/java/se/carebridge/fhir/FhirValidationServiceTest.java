package se.carebridge.fhir;

import org.junit.jupiter.api.Test;
import org.hl7.fhir.r4.model.Resource;
import ca.uhn.fhir.context.FhirContext;

import se.carebridge.patient.dto.PatientResponse;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;
import se.carebridge.appointment.AppointmentStatus;
import se.carebridge.appointment.dto.AppointmentResponse;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

class FhirValidationServiceTest {

    private static final FhirValidationService validator =
        new FhirValidationService();

    private final FhirMapper mapper = new FhirMapper();

    private void assertValid(Resource resource) {
        var result = validator.validate(resource);

        assertTrue(result.isSuccessful(), () ->
            result.getMessages().stream()
                .map(message ->
                    message.getSeverity() + " | " +
                    message.getLocationString() + " | " +
                    message.getMessage())
                .collect(
                    java.util.stream.Collectors.joining("\n")));
    }

    @Test
    void validatesPatient() {
        var resource = mapper.toPatientResource(
            new PatientResponse(
                1L, "Synthetic", "Patient", 2000, 5L));

        assertValid(resource);
    }

    @Test
    void validatesOrganization() {
        var resource = mapper.toOrganizationResource(
            new HealthcareUnitResponse(
                5L, "CareBridge Kalmar", "Kalmar",
                "CB-005", OffsetDateTime.now()));

        assertValid(resource);
    }

    @Test
    void validatesAppointment() {
        var start = LocalDateTime.of(
            2027, 1, 15, 10, 0);

        var resource = mapper.toAppointmentResource(
            new AppointmentResponse(
                1L, 2L, 5L, start,
                AppointmentStatus.SCHEDULED,
                start.plusMinutes(30),
                "Europe/Stockholm"));

        assertValid(resource);
    }

    @Test
    void validatesCapabilityStatement() {
        var fhirResource = new FhirResource();
        fhirResource.mapper = mapper;
        var resource = (Resource) FhirContext.forR4Cached()
            .newJsonParser()
            .parseResource(fhirResource.metadata());

        assertValid(resource);
    }
}

package se.carebridge.fhir;

import org.hl7.fhir.r4.model.Resource;
import org.junit.jupiter.api.Test;

import se.carebridge.patient.dto.PatientResponse;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;
import se.carebridge.appointment.dto.AppointmentResponse;
import se.carebridge.appointment.AppointmentStatus;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

class FhirProfileIntegrationTest {

    private final FhirMapper mapper = new FhirMapper();

    private final FhirValidationService validator =
        new FhirValidationService();

    private void verify(Resource resource, String profile) {

        String expected =
            "https://carebridge.example/fhir/StructureDefinition/"
                + profile;

        assertTrue(resource.getMeta().getProfile().stream()
            .anyMatch(value -> expected.equals(value.getValue())));

        var result = validator.validate(resource);

        assertTrue(result.isSuccessful(),
            () -> result.getMessages().toString());
    }

    @Test
    void mappedPatientConformsToProfile() {

        var patient = new PatientResponse(
            1L, "Synthetic", "Patient", 1990, 1L);

        verify(mapper.toPatientResource(patient),
            "carebridge-patient");
    }

    @Test
    void mappedOrganizationConformsToProfile() {

        var organization = new HealthcareUnitResponse(
            1L, "Synthetic Unit", "Kalmar", "TEST-001",
            OffsetDateTime.parse("2027-01-15T08:00:00Z"));

        verify(mapper.toOrganizationResource(organization),
            "carebridge-organization");
    }

    @Test
    void mappedAppointmentConformsToProfile() {

        var appointment = new AppointmentResponse(
            1L, 1L, 1L,
            LocalDateTime.parse("2027-01-15T10:00:00"),
            AppointmentStatus.SCHEDULED,
            LocalDateTime.parse("2027-01-15T10:30:00"),
            "Europe/Stockholm");

        verify(mapper.toAppointmentResource(appointment),
            "carebridge-appointment");
    }
}
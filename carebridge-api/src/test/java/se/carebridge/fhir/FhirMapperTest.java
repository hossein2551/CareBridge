package se.carebridge.fhir;

import org.junit.jupiter.api.Test;
import se.carebridge.patient.dto.PatientResponse;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;

import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

class FhirMapperTest {

    private final FhirMapper mapper = new FhirMapper();

    @Test
    void mapsPatientToFhirResource() {
        var result = mapper.toPatientResource(
            new PatientResponse(
                1L, "Synthetic", "Patient", 2000, 5L));

        assertEquals("Patient", result.fhirType());
        assertEquals("1", result.getIdElement().getIdPart());
        assertEquals("2000",
            result.getBirthDateElement().getValueAsString());

        assertEquals("Patient",
            result.getNameFirstRep().getFamily());

        assertEquals("Synthetic",
            result.getNameFirstRep().getGivenAsSingleString());

        assertEquals("Organization/5",
            result.getManagingOrganization().getReference());
    }

    @Test
    void omitsOrganizationWhenPatientHasNoUnit() {
        var result = mapper.toPatientResource(
            new PatientResponse(
                2L, "Synthetic", "Patient", 1995, null));

        assertFalse(result.hasManagingOrganization());
    }

    @Test
    void preservesBirthYearWithoutInventingDate() {
        var result = mapper.toPatientResource(
            new PatientResponse(
                3L, "Test", "Patient", 1985, 1L));

        assertEquals("1985",
            result.getBirthDateElement().getValueAsString());
    }

    @Test
    void mapsHealthcareUnitToOrganization() {
        var result = mapper.toOrganizationResource(
            new HealthcareUnitResponse(
                5L, "CareBridge Kalmar", "Kalmar",
                "CB-005", OffsetDateTime.now()));

        assertEquals("Organization", result.fhirType());
        assertEquals("5", result.getIdElement().getIdPart());
        assertEquals("CareBridge Kalmar", result.getName());

        assertEquals("CB-005",
            result.getIdentifierFirstRep().getValue());

        assertEquals("Kalmar",
            result.getAddressFirstRep().getCity());
    }
}

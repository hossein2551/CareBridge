package se.carebridge.fhir;

import org.junit.jupiter.api.Test;
import se.carebridge.patient.dto.PatientResponse;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;

import java.util.List;
import java.util.Map;
import java.time.OffsetDateTime;

import static org.junit.jupiter.api.Assertions.*;

class FhirMapperTest {

    private final FhirMapper mapper = new FhirMapper();

    @Test
    void mapsPatientToFhirResource() {
        var patient = new PatientResponse(
            1L, "Synthetic", "Patient", 2000, 5L
        );

        var result = mapper.toPatient(patient);

        assertEquals("Patient", result.get("resourceType"));
        assertEquals("1", result.get("id"));
        assertEquals("2000", result.get("birthDate"));

        assertEquals(
            List.of(Map.of(
                "family", "Patient",
                "given", List.of("Synthetic")
            )),
            result.get("name")
        );

        assertEquals(
            Map.of("reference", "Organization/5"),
            result.get("managingOrganization")
        );
    }

    @Test
    void omitsOrganizationWhenPatientHasNoUnit() {
        var patient = new PatientResponse(
            2L, "Synthetic", "Patient", 1995, null
        );

        var result = mapper.toPatient(patient);

        assertFalse(result.containsKey("managingOrganization"));
    }

    @Test
    void preservesBirthYearWithoutInventingDate() {
        var patient = new PatientResponse(
            3L, "Test", "Patient", 1985, 1L
        );

        assertEquals(
            "1985",
            mapper.toPatient(patient).get("birthDate")
        );
    }

    @Test
    void mapsHealthcareUnitToOrganization() {
        var unit = new HealthcareUnitResponse(
            5L,
            "CareBridge Kalmar",
            "Kalmar",
            "CB-005",
            OffsetDateTime.now()
        );

        var result = mapper.toOrganization(unit);

        assertEquals("Organization", result.get("resourceType"));
        assertEquals("5", result.get("id"));
        assertEquals("CareBridge Kalmar", result.get("name"));

        assertEquals(
            List.of(Map.of("value", "CB-005")),
            result.get("identifier")
        );

        assertEquals(
            List.of(Map.of("city", "Kalmar")),
            result.get("address")
        );
    }
}

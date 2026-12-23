package se.carebridge.fhir;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.quarkus.test.InjectMock;

import jakarta.ws.rs.ForbiddenException;
import jakarta.ws.rs.NotFoundException;

import org.junit.jupiter.api.Test;

import se.carebridge.patient.PatientService;
import se.carebridge.patient.dto.PatientResponse;
import se.carebridge.healthcare.HealthcareUnitService;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;
import se.carebridge.security.HealthcareAccessService;

import java.time.OffsetDateTime;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;
import static org.mockito.Mockito.*;

@QuarkusTest
class FhirResourceTest {

    @InjectMock
    PatientService patientService;

    @InjectMock
    HealthcareUnitService healthcareUnitService;

    @InjectMock
    HealthcareAccessService accessService;

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void returnsFhirPatient() {
        when(patientService.getPatientById(1L))
            .thenReturn(new PatientResponse(
                1L, "Synthetic", "Patient", 2000, 5L
            ));

        given()
            .accept("application/fhir+json")
        .when()
            .get("/fhir/Patient/1")
        .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .body("resourceType", equalTo("Patient"))
            .body("id", equalTo("1"))
            .body("birthDate", equalTo("2000"))
            .body("name[0].family", equalTo("Patient"))
            .body("managingOrganization.reference",
                equalTo("Organization/5"));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void returnsFhirOrganization() {
        when(healthcareUnitService.getUnitById(5L))
            .thenReturn(new HealthcareUnitResponse(
                5L, "CareBridge Kalmar", "Kalmar",
                "CB-005", OffsetDateTime.now()
            ));

        given()
            .accept("application/fhir+json")
        .when()
            .get("/fhir/Organization/5")
        .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .body("resourceType", equalTo("Organization"))
            .body("id", equalTo("5"))
            .body("name", equalTo("CareBridge Kalmar"))
            .body("identifier[0].value", equalTo("CB-005"));

        verify(accessService).requireUnitAccess(5L);
    }

    @Test
    void rejectsAnonymousAccess() {
        given()
        .when()
            .get("/fhir/Patient/1")
        .then()
            .statusCode(401);
    }

    @Test
    @TestSecurity(user = "user", roles = "USER")
    void rejectsUnsupportedRole() {
        given()
        .when()
            .get("/fhir/Patient/1")
        .then()
            .statusCode(403);
    }

    @Test
    @TestSecurity(user = "doctor", roles = "DOCTOR")
    void rejectsUnauthorizedPatientAccess() {
        when(patientService.getPatientById(1L))
            .thenThrow(new ForbiddenException());

        given()
        .when()
            .get("/fhir/Patient/1")
        .then()
            .statusCode(403);
    }

    @Test
    @TestSecurity(user = "nurse", roles = "NURSE")
    void rejectsUnauthorizedOrganizationAccess() {
        doThrow(new ForbiddenException())
            .when(accessService).requireUnitAccess(5L);

        given()
        .when()
            .get("/fhir/Organization/5")
        .then()
            .statusCode(403);

        verify(healthcareUnitService, never()).getUnitById(5L);
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void returnsNotFoundForMissingPatient() {
        when(patientService.getPatientById(999999L))
            .thenThrow(new NotFoundException());

        given()
        .when()
            .get("/fhir/Patient/999999")
        .then()
            .statusCode(404);
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void rejectsInvalidResourceId() {
        given()
        .when()
            .get("/fhir/Patient/0")
        .then()
            .statusCode(400);
    }
}

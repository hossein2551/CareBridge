package se.carebridge.fhir;

import ca.uhn.fhir.context.FhirContext;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import org.hl7.fhir.r4.model.OperationOutcome;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class FhirErrorResponseTest {

    private void assertOutcome(
            String path,
            int status,
            OperationOutcome.IssueType expectedCode) {

        String body = given()
            .accept("application/fhir+json")
            .when()
            .get(path)
            .then()
            .statusCode(status)
            .contentType("application/fhir+json")
            .extract()
            .asString();

        var outcome = FhirContext.forR4Cached()
            .newJsonParser()
            .parseResource(OperationOutcome.class, body);

        assertEquals(1, outcome.getIssue().size());

        assertEquals(
            expectedCode,
            outcome.getIssueFirstRep().getCode());

        assertEquals(
            OperationOutcome.IssueSeverity.ERROR,
            outcome.getIssueFirstRep().getSeverity());

        assertFalse(body.contains("java.lang"));
        assertFalse(body.contains("SQLException"));
        assertFalse(body.contains("stackTrace"));
    }

    @Test
    @TestSecurity(user = "admin", roles = {"ADMIN"})
    void invalidPatientIdReturnsOperationOutcome() {
        assertOutcome(
            "/fhir/Patient/0",
            400,
            OperationOutcome.IssueType.INVALID);
    }

    @Test
    @TestSecurity(user = "admin", roles = {"ADMIN"})
    void invalidOrganizationIdReturnsOperationOutcome() {
        assertOutcome(
            "/fhir/Organization/0",
            400,
            OperationOutcome.IssueType.INVALID);
    }

    @Test
    @TestSecurity(user = "admin", roles = {"ADMIN"})
    void invalidAppointmentIdReturnsOperationOutcome() {
        assertOutcome(
            "/fhir/Appointment/0",
            400,
            OperationOutcome.IssueType.INVALID);
    }

    @Test
    @TestSecurity(user = "admin", roles = {"ADMIN"})
    void missingPatientReturnsOperationOutcome() {
        assertOutcome(
            "/fhir/Patient/9223372036854775807",
            404,
            OperationOutcome.IssueType.NOTFOUND);
    }

    @Test
    void anonymousPatientRequestIsRejected() {
        given()
            .accept("application/fhir+json")
            .when()
            .get("/fhir/Patient/1")
            .then()
            .statusCode(401);
    }

    @Test
    @TestSecurity(user = "unauthorized", roles = {"OTHER"})
    void unauthorizedRoleIsRejected() {
        given()
            .accept("application/fhir+json")
            .when()
            .get("/fhir/Patient/1")
            .then()
            .statusCode(403);
    }

    @Test
    void publicMetadataRemainsAccessible() {
        given()
            .accept("application/fhir+json")
            .when()
            .get("/fhir/metadata")
            .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .body("resourceType",
                org.hamcrest.Matchers.equalTo(
                    "CapabilityStatement"));
    }
}

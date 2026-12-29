package se.carebridge.fhir;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;

import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

@QuarkusTest
class FhirSearchResourceTest {

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void searchesPatients() {
        given()
            .queryParam("_count", 2)
        .when()
            .get("/fhir/Patient")
        .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .body("resourceType", equalTo("Bundle"))
            .body("type", equalTo("searchset"))
            .body("total", greaterThanOrEqualTo(0))
            .body("link.relation", hasItem("self"));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void searchesOrganizations() {
        given()
            .queryParam("_count", 2)
        .when()
            .get("/fhir/Organization")
        .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .body("resourceType", equalTo("Bundle"))
            .body("type", equalTo("searchset"))
            .body("total", greaterThanOrEqualTo(0));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void searchesAppointments() {
        given()
            .queryParam("status", "booked")
            .queryParam("date", "2027-01-15")
        .when()
            .get("/fhir/Appointment")
        .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .body("resourceType", equalTo("Bundle"))
            .body("type", equalTo("searchset"))
            .body("total", greaterThanOrEqualTo(0));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void returnsEmptyBundleForUnknownPatient() {
        given()
            .queryParam("_id", Long.MAX_VALUE)
        .when()
            .get("/fhir/Patient")
        .then()
            .statusCode(200)
            .body("type", equalTo("searchset"))
            .body("total", equalTo(0));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void rejectsUnsupportedParameter() {
        given()
            .queryParam("_include", "Patient:organization")
        .when()
            .get("/fhir/Patient")
        .then()
            .statusCode(400)
            .body("resourceType", equalTo("OperationOutcome"));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void rejectsInvalidAppointmentStatus() {
        given()
            .queryParam("status", "invalid")
        .when()
            .get("/fhir/Appointment")
        .then()
            .statusCode(400)
            .body("resourceType", equalTo("OperationOutcome"));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void rejectsInvalidPagination() {
        given()
            .queryParam("_count", 101)
        .when()
            .get("/fhir/Organization")
        .then()
            .statusCode(400)
            .body("resourceType", equalTo("OperationOutcome"));
    }

    @Test
    void rejectsAnonymousPatientSearch() {
        given()
        .when()
            .get("/fhir/Patient")
        .then()
            .statusCode(401);
    }

    @Test
    void rejectsAnonymousOrganizationSearch() {
        given()
        .when()
            .get("/fhir/Organization")
        .then()
            .statusCode(401);
    }

    @Test
    void rejectsAnonymousAppointmentSearch() {
        given()
        .when()
            .get("/fhir/Appointment")
        .then()
            .statusCode(401);
    }

    @Test
    @TestSecurity(user = "unauthorized", roles = "OTHER")
    void rejectsUnauthorizedRole() {
        given()
        .when()
            .get("/fhir/Patient")
        .then()
            .statusCode(403);
    }
}

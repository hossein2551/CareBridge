package se.carebridge.error;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;

import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

@QuarkusTest
@TestSecurity(user = "admin", roles = "ADMIN")
class ValidationProblemHttpTest {

    @Test
    void shouldReturnPatientValidationProblem() {

        given()
            .contentType("application/json")
            .body("""
                {
                  "firstName": "",
                  "lastName": "",
                  "birthYear": 1800
                }
                """)
            .when()
            .post("/api/patients")
            .then()
            .statusCode(400)
            .contentType("application/problem+json")
            .body("type", equalTo("about:blank"))
            .body("title", equalTo("Bad Request"))
            .body("status", equalTo(400))
            .body("detail", equalTo("Request validation failed."))
            .body("instance", equalTo("/api/patients"))
            .body("errors.size()", greaterThanOrEqualTo(3))
            .body("errors.field", hasItems(
                endsWith("firstName"),
                endsWith("lastName"),
                endsWith("birthYear")
            ));
    }

    @Test
    void shouldReturnHealthcareUnitValidationProblem() {

        given()
            .contentType("application/json")
            .body("""
                {
                  "name": "",
                  "city": "",
                  "organizationCode": ""
                }
                """)
            .when()
            .post("/api/healthcare-units")
            .then()
            .statusCode(400)
            .contentType("application/problem+json")
            .body("status", equalTo(400))
            .body("errors.size()", greaterThanOrEqualTo(3))
            .body("errors.field", hasItems(
                endsWith("name"),
                endsWith("city"),
                endsWith("organizationCode")
            ));
    }

    @Test
    void shouldReturnAppointmentValidationProblem() {

        given()
            .contentType("application/json")
            .body("""
                {
                  "appointmentTime": "2000-01-01T10:00:00"
                }
                """)
            .when()
            .post("/api/appointments")
            .then()
            .statusCode(400)
            .contentType("application/problem+json")
            .body("status", equalTo(400))
            .body("instance", equalTo("/api/appointments"))
            .body("errors.field", hasItem(
                endsWith("appointmentTime")
            ));
    }

    @Test
    void shouldNotExposeRejectedInputValues() {

        String sensitiveValue = "PRIVATE-TEST-VALUE".repeat(20);

        given()
            .contentType("application/json")
            .body(java.util.Map.of(
                "firstName", sensitiveValue,
                "lastName", "Test",
                "birthYear", 2000
            ))
            .when()
            .post("/api/patients")
            .then()
            .statusCode(400)
            .contentType("application/problem+json")
            .body(not(containsString("PRIVATE-TEST-VALUE")))
            .body(not(containsString("invalidValue")))
            .body(not(containsString("stackTrace")))
            .body("errors.field", hasItem(
                endsWith("firstName")
            ));
    }
}

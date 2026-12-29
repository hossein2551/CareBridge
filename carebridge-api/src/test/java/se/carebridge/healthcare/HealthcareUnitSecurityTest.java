package se.carebridge.healthcare;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;

@QuarkusTest
class HealthcareUnitSecurityTest {

    private static final String PATH = "/api/healthcare-units";

    private void verifyCreateDenied(int status) {
        given()
            .contentType("application/json")
            .body("""
                {
                    "name": "Security Test Unit",
                    "city": "Kalmar",
                    "organizationCode": "SECURITY-TEST"
                }
                """)
        .when()
            .post(PATH)
        .then()
            .statusCode(status);
    }

    @Test
    void shouldRejectAnonymousRead() {
        given().when().get(PATH).then().statusCode(401);
    }

    @Test
    void shouldRejectAnonymousCreate() {
        verifyCreateDenied(401);
    }

    @Test
    @TestSecurity(user = "doctor", roles = {"DOCTOR"})
    void shouldRejectDoctorCreate() {
        verifyCreateDenied(403);
    }

    @Test
    @TestSecurity(user = "nurse", roles = {"NURSE"})
    void shouldRejectNurseCreate() {
        verifyCreateDenied(403);
    }

    @Test
    @TestSecurity(user = "user", roles = {"USER"})
    void shouldRejectUnauthorizedRoleCreate() {
        verifyCreateDenied(403);
    }

    @Test
    @TestSecurity(user = "user", roles = {"USER"})
    void shouldRejectUnauthorizedRoleRead() {
        given().when().get(PATH).then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "doctor", roles = {"DOCTOR"})
    void shouldAllowDoctorRead() {
        given().when().get(PATH).then().statusCode(200);
    }

    @Test
    @TestSecurity(user = "nurse", roles = {"NURSE"})
    void shouldAllowNurseRead() {
        given().when().get(PATH).then().statusCode(200);
    }
}

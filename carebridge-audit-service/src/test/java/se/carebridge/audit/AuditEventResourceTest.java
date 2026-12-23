package se.carebridge.audit;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;

@QuarkusTest
class AuditEventResourceTest {

    private static final String BASE = "/api/audit/events";

    @Test
    void anonymousUserIsRejected() {
        given()
            .when().get(BASE)
            .then().statusCode(401);
    }

    @Test
    @TestSecurity(user = "test-admin", roles = {"ADMIN"})
    void adminCanReadEvents() {
        given()
            .when().get(BASE)
            .then().statusCode(200);
    }

    @Test
    @TestSecurity(user = "test-doctor", roles = {"DOCTOR"})
    void doctorCannotReadEvents() {
        given()
            .when().get(BASE)
            .then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "test-nurse", roles = {"NURSE"})
    void nurseCannotReadEvents() {
        given()
            .when().get(BASE)
            .then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "test-admin", roles = {"ADMIN"})
    void invalidEventIdIsRejected() {
        given()
            .when().get(BASE + "/invalid-uuid")
            .then().statusCode(400);
    }

    @Test
    @TestSecurity(user = "test-admin", roles = {"ADMIN"})
    void unknownEventReturnsNotFound() {
        given()
            .when().get(BASE + "/00000000-0000-0000-0000-000000000000")
            .then().statusCode(404);
    }

    @Test
    @TestSecurity(user = "test-admin", roles = {"ADMIN"})
    void negativeOffsetIsRejected() {
        given()
            .queryParam("offset", -1)
            .when().get(BASE)
            .then().statusCode(400);
    }

    @Test
    @TestSecurity(user = "test-admin", roles = {"ADMIN"})
    void excessiveLimitIsRejected() {
        given()
            .queryParam("limit", 101)
            .when().get(BASE)
            .then().statusCode(400);
    }

    @Test
    @TestSecurity(user = "test-admin", roles = {"ADMIN"})
    void invalidTimestampIsRejected() {
        given()
            .queryParam("from", "invalid")
            .queryParam("to", "2026-12-31T00:00:00Z")
            .when().get(BASE + "/time-range")
            .then().statusCode(400);
    }

    @Test
    @TestSecurity(user = "test-admin", roles = {"ADMIN"})
    void reversedTimeRangeIsRejected() {
        given()
            .queryParam("from", "2026-12-31T00:00:00Z")
            .queryParam("to", "2026-12-01T00:00:00Z")
            .when().get(BASE + "/time-range")
            .then().statusCode(400);
    }
}
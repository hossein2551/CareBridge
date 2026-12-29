package se.carebridge.audit.messaging;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;

@QuarkusTest
class DeadLetterReplaySecurityTest {

    private static final String BASE =
        "/api/admin/dead-letters";

    @Test
    void anonymousUserIsRejected() {
        given()
            .when().post(BASE + "/audit/replay")
            .then().statusCode(401);
    }

    @Test
    @TestSecurity(user = "test-doctor", roles = {"DOCTOR"})
    void doctorCannotReplayAuditMessages() {
        given()
            .when().post(BASE + "/audit/replay")
            .then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "test-nurse", roles = {"NURSE"})
    void nurseCannotReplayNotificationMessages() {
        given()
            .when().post(BASE + "/notification/replay")
            .then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "test-user", roles = {"USER"})
    void ordinaryUserCannotReplayMessages() {
        given()
            .when().post(BASE + "/audit/replay")
            .then().statusCode(403);
    }

    @Test
    @TestSecurity(user = "test-admin", roles = {"ADMIN"})
    void adminCanAccessReplayEndpoint() {
        given()
            .when().post(BASE + "/unknown/replay")
            .then().statusCode(400);
    }

    @Test
    @TestSecurity(user = "test-doctor", roles = {"DOCTOR"})
    void authorizationOccursBeforeServiceValidation() {
        given()
            .when().post(BASE + "/unknown/replay")
            .then().statusCode(403);
    }
}

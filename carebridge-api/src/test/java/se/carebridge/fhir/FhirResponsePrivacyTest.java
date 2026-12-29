package se.carebridge.fhir;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.equalTo;

@QuarkusTest
class FhirResponsePrivacyTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "/fhir/Patient",
        "/fhir/Organization",
        "/fhir/Appointment"
    })
    @TestSecurity(user = "admin", roles = "ADMIN")
    void successfulSearchResponsesAreNotCached(String path) {
        given()
            .queryParam("_count", 1)
        .when()
            .get(path)
        .then()
            .statusCode(200)
            .header("Cache-Control", equalTo("no-store"))
            .header("Referrer-Policy", equalTo("no-referrer"));
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void invalidSearchResponsesAreNotCached() {
        given()
            .queryParam("_count", 0)
        .when()
            .get("/fhir/Patient")
        .then()
            .statusCode(400)
            .header("Cache-Control", equalTo("no-store"))
            .header("Referrer-Policy", equalTo("no-referrer"));
    }

    @Test
    void publicMetadataIsNotCached() {
        given()
        .when()
            .get("/fhir/metadata")
        .then()
            .statusCode(200)
            .header("Cache-Control", equalTo("no-store"))
            .header("Referrer-Policy", equalTo("no-referrer"));
    }
}
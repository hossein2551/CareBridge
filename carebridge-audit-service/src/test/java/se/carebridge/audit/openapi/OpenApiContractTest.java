package se.carebridge.audit.openapi;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.api.Test;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.*;

@QuarkusTest
class OpenApiContractTest {

    @Test
    void shouldExposeOpenApiDocument() {

        given()
            .accept("application/json")
            .when()
            .get("/q/openapi?format=json")
            .then()
            .statusCode(200)
            .body("openapi", startsWith("3."))
            .body("info.title", equalTo("CareBridge Audit API"))
            .body("info.version", equalTo("2.0.0"))
            .body("paths", hasKey("/api/audit/events"));
    }

    @org.junit.jupiter.api.Test
    void shouldExposeSwaggerUi() {
        io.restassured.RestAssured.given()
                .redirects().follow(true)
                .when().get("/q/swagger-ui/")
                .then()
                .statusCode(200)
                .body(org.hamcrest.Matchers.containsString("SwaggerUIBundle"));
    }
}

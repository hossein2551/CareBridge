package se.carebridge.fhir;

import io.quarkus.test.junit.QuarkusTest;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class FhirOpenApiContractTest {

    private Map<String, Object> operation(String path) {
        var document = given()
            .queryParam("format", "json")
            .when()
            .get("/q/openapi")
            .then()
            .statusCode(200)
            .extract()
            .jsonPath();

        Map<String, Object> operation =
            document.getMap("paths.'" + path + "'.get");

        assertNotNull(operation, "Missing endpoint: " + path);

        return operation;
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/fhir/Patient/{id}",
        "/fhir/Organization/{id}",
        "/fhir/Appointment/{id}",
        "/fhir/metadata",
        "/fhir/Patient",
        "/fhir/Organization",
        "/fhir/Appointment"
    })
    void documentsFhirJsonObjectResponses(String path) {

        var operation = operation(path);

        var responses = (Map<?, ?>) operation.get("responses");
        assertNotNull(responses);

        var success = (Map<?, ?>) responses.get("200");
        assertNotNull(success);

        var content = (Map<?, ?>) success.get("content");
        assertNotNull(content);

        var fhir = (Map<?, ?>) content.get("application/fhir+json");
        assertNotNull(fhir);

        var schema = (Map<?, ?>) fhir.get("schema");
        assertNotNull(schema);

        assertEquals("object", schema.get("type"));
        assertNotNull(operation.get("operationId"));
    }

    private void verifyParameters(
            String path, Set<String> expected) {

        var operation = operation(path);

        var parameters = (List<?>) operation.get("parameters");
        assertNotNull(parameters);

        Set<String> actual = new HashSet<>();

        for (Object value : parameters) {
            var parameter = (Map<?, ?>) value;

            if ("query".equals(parameter.get("in"))) {
                String name = (String) parameter.get("name");
                actual.add(name);

                assertNotEquals(true, parameter.get("required"));

                var schema = (Map<?, ?>) parameter.get("schema");
                assertNotNull(schema);

                String expectedType =
                    Set.of("_count", "_offset").contains(name)
                        ? "integer" : "string";

                assertEquals(expectedType, schema.get("type"));
            }
        }

        assertEquals(expected, actual);
    }

    @Test
    void documentsPatientSearchParameters() {
        verifyParameters("/fhir/Patient", Set.of(
            "_id", "name", "family", "given",
            "birthdate", "organization", "_count", "_offset"));
    }

    @Test
    void documentsOrganizationSearchParameters() {
        verifyParameters("/fhir/Organization", Set.of(
            "_id", "name", "identifier",
            "address-city", "_count", "_offset"));
    }

    @Test
    void documentsAppointmentSearchParameters() {
        verifyParameters("/fhir/Appointment", Set.of(
            "_id", "patient", "status",
            "date", "_count", "_offset"));
    }
}
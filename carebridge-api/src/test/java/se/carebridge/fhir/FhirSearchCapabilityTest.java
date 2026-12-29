package se.carebridge.fhir;

import ca.uhn.fhir.context.FhirContext;

import io.quarkus.test.junit.QuarkusTest;

import org.hl7.fhir.r4.model.CapabilityStatement;
import org.junit.jupiter.api.Test;

import jakarta.inject.Inject;

import java.util.Set;
import java.util.stream.Collectors;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class FhirSearchCapabilityTest {

    @Inject
    FhirValidationService validationService;

    private CapabilityStatement metadata() {

        String body = given()
            .when()
            .get("/fhir/metadata")
            .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .extract()
            .asString();

        return FhirContext.forR4Cached()
            .newJsonParser()
            .parseResource(CapabilityStatement.class, body);
    }

    private CapabilityStatement.CapabilityStatementRestResourceComponent
            resource(String type) {

        return metadata()
            .getRestFirstRep()
            .getResource()
            .stream()
            .filter(item -> type.equals(item.getType()))
            .findFirst()
            .orElseThrow();
    }

    private void verifySearchParameters(
            String type, Set<String> expected) {

        var resource = resource(type);

        var actual = resource.getSearchParam()
            .stream()
            .map(parameter -> parameter.getName())
            .collect(Collectors.toSet());

        assertEquals(expected, actual);

        assertEquals(
            expected.size(),
            resource.getSearchParam().size());

        assertTrue(resource.getSearchParam()
            .stream()
            .allMatch(parameter ->
                parameter.hasType() &&
                parameter.hasDocumentation()));
    }

    @Test
    void advertisesPatientSearchParameters() {

        verifySearchParameters(
            "Patient",
            Set.of(
                "_id", "_count", "_offset",
                "name", "family", "given",
                "birthdate", "organization"));
    }

    @Test
    void advertisesOrganizationSearchParameters() {

        verifySearchParameters(
            "Organization",
            Set.of(
                "_id", "_count", "_offset",
                "name", "identifier", "address-city"));
    }

    @Test
    void advertisesAppointmentSearchParameters() {

        verifySearchParameters(
            "Appointment",
            Set.of(
                "_id", "_count", "_offset",
                "patient", "status", "date"));
    }

    @Test
    void preservesReadAndSearchInteractions() {

        var resources = metadata()
            .getRestFirstRep()
            .getResource();

        assertEquals(3, resources.size());

        for (var resource : resources) {

            var interactions = resource.getInteraction()
                .stream()
                .map(item -> item.getCode())
                .collect(Collectors.toSet());

            assertEquals(
                Set.of(
                    CapabilityStatement
                        .TypeRestfulInteraction.READ,
                    CapabilityStatement
                        .TypeRestfulInteraction.SEARCHTYPE),
                interactions);
        }
    }

    @Test
    void validatesUpdatedCapabilityStatement() {

        var result = validationService.validate(metadata());

        assertTrue(
            result.isSuccessful(),
            () -> result.getMessages().toString());
    }

    @Test
    void documentsCustomPaginationLimit() {

        var offset = resource("Patient")
            .getSearchParam()
            .stream()
            .filter(item ->
                "_offset".equals(item.getName()))
            .findFirst()
            .orElseThrow();

        assertTrue(
            offset.getDocumentation()
                .contains("CareBridge-specific"));

        assertTrue(
            offset.getDocumentation()
                .contains("1000000"));
    }
}

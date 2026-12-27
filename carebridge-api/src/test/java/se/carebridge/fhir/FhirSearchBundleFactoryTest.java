package se.carebridge.fhir;

import jakarta.ws.rs.core.MultivaluedHashMap;

import org.hl7.fhir.r4.model.Bundle;
import org.hl7.fhir.r4.model.Patient;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FhirSearchBundleFactoryTest {

    private final FhirSearchBundleFactory factory =
        new FhirSearchBundleFactory();

    private final URI baseUri =
        URI.create("http://localhost:5174/fhir");

    private Patient patient(Long id) {
        var patient = new Patient();
        patient.setId(id.toString());
        patient.addName().setFamily("Synthetic");
        return patient;
    }

    private Bundle create(
            List<Long> ids,
            long total,
            int offset,
            int count) {

        return factory.create(
            new FhirSearchPage<>(ids, total, offset, count),
            this::patient,
            baseUri,
            "Patient",
            new MultivaluedHashMap<String, String>());
    }

    @Test
    void createsSearchsetBundle() {
        Bundle bundle = create(List.of(1L, 2L), 5, 0, 2);

        assertEquals(
            Bundle.BundleType.SEARCHSET, bundle.getType());

        assertEquals(5, bundle.getTotal());
        assertEquals(2, bundle.getEntry().size());

        assertEquals(
            Bundle.SearchEntryMode.MATCH,
            bundle.getEntryFirstRep().getSearch().getMode());
    }

    @Test
    void createsAbsoluteResourceFullUrl() {
        Bundle bundle = create(List.of(42L), 1, 0, 20);

        assertEquals(
            "http://localhost:5174/fhir/Patient/42",
            bundle.getEntryFirstRep().getFullUrl());

        assertInstanceOf(
            Patient.class,
            bundle.getEntryFirstRep().getResource());
    }

    @Test
    void createsFirstPageLinks() {
        Bundle bundle = create(List.of(1L, 2L), 5, 0, 2);

        assertNotNull(bundle.getLink("self"));
        assertNotNull(bundle.getLink("first"));
        assertNotNull(bundle.getLink("next"));
        assertNull(bundle.getLink("previous"));

        assertTrue(bundle.getLink("next")
            .getUrl().contains("_offset=2"));
    }

    @Test
    void createsMiddlePageLinks() {
        Bundle bundle = create(List.of(3L, 4L), 5, 2, 2);

        assertTrue(bundle.getLink("self")
            .getUrl().contains("_offset=2"));

        assertTrue(bundle.getLink("previous")
            .getUrl().contains("_offset=0"));

        assertTrue(bundle.getLink("next")
            .getUrl().contains("_offset=4"));
    }

    @Test
    void omitsNextLinkOnLastPage() {
        Bundle bundle = create(List.of(5L), 5, 4, 2);

        assertNull(bundle.getLink("next"));
        assertNotNull(bundle.getLink("previous"));
        assertEquals(1, bundle.getEntry().size());
        assertEquals(5, bundle.getTotal());
    }

    @Test
    void handlesEmptySearchResults() {
        Bundle bundle = create(List.of(), 0, 0, 20);

        assertEquals(0, bundle.getTotal());
        assertTrue(bundle.getEntry().isEmpty());

        assertNotNull(bundle.getLink("self"));
        assertNull(bundle.getLink("next"));
        assertNull(bundle.getLink("previous"));
    }

    @Test
    void preservesFiltersAndReplacesPagination() {
        var parameters =
            new MultivaluedHashMap<String, String>();

        parameters.add("family", "Synthetic");
        parameters.add("birthdate", "2000");
        parameters.add("_offset", "0");
        parameters.add("_count", "2");

        Bundle bundle = factory.create(
            new FhirSearchPage<>(
                List.of(1L, 2L), 5, 0, 2),
            this::patient,
            baseUri,
            "Patient",
            parameters);

        String next = bundle.getLink("next").getUrl();

        assertTrue(next.contains("family=Synthetic"));
        assertTrue(next.contains("birthdate=2000"));
        assertTrue(next.contains("_offset=2"));
        assertTrue(next.contains("_count=2"));

        assertFalse(next.contains("_offset=0"));

        assertEquals(1,
            next.split("_offset=", -1).length - 1);

        assertEquals(1,
            next.split("_count=", -1).length - 1);
    }

    @Test
    void encodesSpecialCharactersInFilters() {
        var parameters =
            new MultivaluedHashMap<String, String>();

        parameters.add("name", "A&B");

        Bundle bundle = factory.create(
            new FhirSearchPage<>(
                List.of(1L), 1, 0, 20),
            this::patient,
            baseUri,
            "Patient",
            parameters);

        String url = bundle.getLink("self").getUrl();

        assertTrue(url.contains("name=A%26B"));
        assertFalse(url.contains("name=A&B"));
    }

    @Test
    void respectsMaximumOffset() {
        Bundle bundle = create(
            List.of(1L), 1_000_002L, 1_000_000, 1);

        assertNull(bundle.getLink("next"));
        assertNotNull(bundle.getLink("previous"));
    }

    @Test
    void validatesBundleAgainstFhirR4() {
        Bundle bundle = create(List.of(1L, 2L), 2, 0, 20);

        var result =
            new FhirValidationService().validate(bundle);

        assertTrue(result.isSuccessful(),
            () -> result.getMessages().toString());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {
        "A+B", "A%B", "A%20B", "A&B",
        "A=B", "{name}", "O\u0308berg", "A B",
        "A#B", "A?B"
    })
    void preservesEncodedFilterValues(String value) {

        var parameters =
            new MultivaluedHashMap<String, String>();

        parameters.add("name", value);

        Bundle bundle = factory.create(
            new FhirSearchPage<>(
                List.of(1L), 2, 0, 1),
            this::patient,
            baseUri,
            "Patient",
            parameters);

        for (String relation : List.of("self", "next")) {

            URI uri = URI.create(
                bundle.getLink(relation).getUrl());

            String encodedValue = java.util.Arrays
                .stream(uri.getRawQuery().split("&"))
                .filter(part -> part.startsWith("name="))
                .findFirst()
                .orElseThrow()
                .substring("name=".length());

            String decodedValue =
                java.net.URLDecoder.decode(
                    encodedValue,
                    java.nio.charset.StandardCharsets.UTF_8);

            assertEquals(value, decodedValue);
            assertNull(uri.getFragment());
        }
    }
}

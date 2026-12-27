package se.carebridge.error;

import jakarta.ws.rs.core.UriInfo;
import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.OperationOutcome;
import se.carebridge.fhir.FhirMapper;
import se.carebridge.fhir.FhirOperationOutcomeFactory;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class InternalProblemMapperTest {

    @Test
    void shouldHideSensitiveExceptionDetails() {

        var mapper = new InternalProblemMapper();
        mapper.uriInfo = mock(UriInfo.class);
        mapper.fhirMapper = new FhirMapper();
        mapper.outcomeFactory = new FhirOperationOutcomeFactory();

        when(mapper.uriInfo.getRequestUri()).thenReturn(
            URI.create("http://localhost/api/test?secret=private")
        );

        try (var response = mapper.toResponse(
                new IllegalStateException("Sensitive database error"))) {

            assertEquals(500, response.getStatus());

            assertEquals(
                "application/problem+json",
                response.getMediaType().toString()
            );

            var problem = (Map<?, ?>) response.getEntity();

            assertEquals(500, problem.get("status"));
            assertEquals("/api/test", problem.get("instance"));

            assertDoesNotThrow(() ->
                UUID.fromString(problem.get("errorId").toString())
            );

            assertFalse(problem.toString().contains(
                "Sensitive database error"));

            assertFalse(problem.toString().contains("secret"));
            assertFalse(problem.toString().contains("private"));
        }
    }

    @Test
    void shouldReturnSafeOperationOutcomeForFhir() {

        var mapper = new InternalProblemMapper();
        mapper.uriInfo = mock(UriInfo.class);
        mapper.fhirMapper = new FhirMapper();
        mapper.outcomeFactory = new FhirOperationOutcomeFactory();

        when(mapper.uriInfo.getRequestUri()).thenReturn(
            URI.create("http://localhost/fhir/Patient/1?secret=private")
        );

        try (var response = mapper.toResponse(
                new IllegalStateException("Internal error"))) {

            assertEquals(500, response.getStatus());
            assertEquals(
                "application/fhir+json",
                response.getMediaType().toString()
            );

            assertTrue(response.hasEntity());

            String json = (String) response.getEntity();

            var outcome = FhirContext.forR4Cached()
                .newJsonParser()
                .parseResource(OperationOutcome.class, json);

            assertEquals(1, outcome.getIssue().size());

            var issue = outcome.getIssueFirstRep();

            assertEquals(
                OperationOutcome.IssueSeverity.ERROR,
                issue.getSeverity()
            );

            assertEquals(
                OperationOutcome.IssueType.EXCEPTION,
                issue.getCode()
            );

            assertEquals(
                "The request could not be completed.",
                issue.getDiagnostics()
            );

            assertFalse(json.contains("Internal error"));
            assertFalse(json.contains("secret"));
            assertFalse(json.contains("private"));
        }
    }
}

package se.carebridge.notification.error;

import jakarta.ws.rs.core.UriInfo;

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
    void shouldNotReturnProblemDetailsForFhir() {

        var mapper = new InternalProblemMapper();
        mapper.uriInfo = mock(UriInfo.class);

        when(mapper.uriInfo.getRequestUri()).thenReturn(
            URI.create("http://localhost/fhir/Patient/1")
        );

        try (var response = mapper.toResponse(
                new IllegalStateException("Internal error"))) {

            assertEquals(500, response.getStatus());
            assertFalse(response.hasEntity());
        }
    }
}

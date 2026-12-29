package se.carebridge.notification.error;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.URI;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ApiProblemMapperTest {

    private ApiProblemMapper mapper;
    private UriInfo uriInfo;

    @BeforeEach
    void setup() {

        mapper = new ApiProblemMapper();
        uriInfo = mock(UriInfo.class);

        when(uriInfo.getRequestUri()).thenReturn(
            URI.create("http://localhost/api/appointments")
        );

        mapper.uriInfo = uriInfo;
    }

    @ParameterizedTest
    @ValueSource(ints = {
        400, 401, 403, 404, 405, 409,
        415, 422, 429, 500, 503
    })
    void shouldReturnStandardProblemDetails(int status) {

        var exception = new WebApplicationException(
            "Sensitive internal information",
            Response.status(status).build()
        );

        try (var response = mapper.toResponse(exception)) {

            assertEquals(status, response.getStatus());

            assertEquals(
                "application/problem+json",
                response.getMediaType().toString()
            );

            var problem = (Map<?, ?>) response.getEntity();

            assertEquals("about:blank", problem.get("type"));
            assertEquals(status, problem.get("status"));

            assertEquals(
                "/api/appointments",
                problem.get("instance")
            );

            assertNotNull(problem.get("title"));
            assertNotNull(problem.get("detail"));

            assertFalse(problem.toString().contains(
                "Sensitive internal information"
            ));
        }
    }

    @Test
    void shouldPreserveAuthenticationHeader() {

        var original = Response.status(401)
            .header("WWW-Authenticate", "Bearer")
            .build();

        try (var response = mapper.toResponse(
                new WebApplicationException(original))) {

            assertEquals(
                "Bearer",
                response.getHeaderString("WWW-Authenticate")
            );
        }
    }

    @Test
    void shouldPreserveRetryAfterHeader() {

        var original = Response.status(503)
            .header("Retry-After", "30")
            .build();

        try (var response = mapper.toResponse(
                new WebApplicationException(original))) {

            assertEquals(
                "30",
                response.getHeaderString("Retry-After")
            );
        }
    }

    @Test
    void shouldPreserveAllowedMethodsHeader() {

        var original = Response.status(405)
            .header("Allow", "GET, POST")
            .build();

        try (var response = mapper.toResponse(
                new WebApplicationException(original))) {

            assertEquals(
                "GET, POST",
                response.getHeaderString("Allow")
            );
        }
    }

    @Test
    void shouldNotExposeQueryParameters() {

        when(uriInfo.getRequestUri()).thenReturn(
            URI.create(
                "http://localhost/api/patients?name=private"
            )
        );

        try (var response = mapper.toResponse(
                new WebApplicationException(400))) {

            var problem = (Map<?, ?>) response.getEntity();

            assertEquals(
                "/api/patients",
                problem.get("instance")
            );

            assertFalse(problem.toString().contains("private"));
        }
    }

    @Test
    void shouldPreserveFhirResponse() {

        when(uriInfo.getRequestUri()).thenReturn(
            URI.create("http://localhost/fhir/Patient/1")
        );

        var original = Response.status(404)
            .type("application/fhir+json")
            .entity("Original FHIR response")
            .build();

        try (var response = mapper.toResponse(
                new WebApplicationException(original))) {

            assertSame(original, response);
            assertEquals(404, response.getStatus());

            assertEquals(
                "Original FHIR response",
                response.getEntity()
            );
        }
    }

    @Test
    void shouldPreserveRedirectResponse() {

        var original = Response.status(307)
            .location(URI.create("/api/patients"))
            .build();

        try (var response = mapper.toResponse(
                new WebApplicationException(original))) {

            assertSame(original, response);
            assertEquals(307, response.getStatus());
        }
    }
}

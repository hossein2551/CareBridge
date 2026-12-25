package se.carebridge.notification.error;

import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import java.util.LinkedHashMap;
import java.util.Map;

@Provider
public class ApiProblemMapper
        implements ExceptionMapper<WebApplicationException> {

    @Context
    UriInfo uriInfo;

    @Override
    public Response toResponse(WebApplicationException exception) {

        Response original = exception.getResponse();

        String path = uriInfo.getRequestUri().getRawPath();

        if (path.equals("/fhir") || path.startsWith("/fhir/")) {
            return original;
        }

        int status = original.getStatus();

        if (status < 400 || status > 599) {
            return original;
        }

        String title = original.getStatusInfo().getReasonPhrase();

        Map<String, Object> problem = new LinkedHashMap<>();

        problem.put("type", "about:blank");
        problem.put("title", title);
        problem.put("status", status);
        problem.put("detail", safeDetail(status));
        problem.put("instance", path);

        return Response.fromResponse(original)
            .type("application/problem+json")
            .entity(problem)
            .build();
    }

    private String safeDetail(int status) {

        return switch (status) {
            case 400 -> "The request contains invalid data.";
            case 401 -> "Authentication is required.";
            case 403 -> "Access to this resource is forbidden.";
            case 404 -> "The requested resource was not found.";
            case 405 -> "The HTTP method is not supported.";
            case 409 -> "The request conflicts with the current resource state.";
            case 415 -> "The request media type is not supported.";
            case 422 -> "The request could not be processed.";
            case 429 -> "Too many requests.";
            case 503 -> "The service is temporarily unavailable.";
            default -> status >= 500
                ? "An internal server error occurred."
                : "The request could not be completed.";
        };
    }
}

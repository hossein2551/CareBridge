package se.carebridge.notification.error;

import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;

import org.jboss.logging.Logger;

import java.util.Map;
import java.util.UUID;

@Provider
public class InternalProblemMapper
        implements ExceptionMapper<RuntimeException> {

    private static final Logger LOG =
        Logger.getLogger(InternalProblemMapper.class);

    @Context
    UriInfo uriInfo;

    @Override
    public Response toResponse(RuntimeException exception) {

        String errorId = UUID.randomUUID().toString();

        LOG.errorf(
            "Unexpected REST error. errorId=%s, exceptionType=%s",
            errorId,
            exception.getClass().getName()
        );

        String path = uriInfo.getRequestUri().getRawPath();

        if (path.equals("/fhir") || path.startsWith("/fhir/")) {
            return Response.serverError().build();
        }

        return Response.serverError()
            .type("application/problem+json")
            .entity(Map.of(
                "type", "about:blank",
                "title", "Internal Server Error",
                "status", 500,
                "detail", "An internal server error occurred.",
                "instance", path,
                "errorId", errorId
            ))
            .build();
    }
}

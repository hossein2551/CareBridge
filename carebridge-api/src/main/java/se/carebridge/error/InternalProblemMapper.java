package se.carebridge.error;

import jakarta.inject.Inject;
import se.carebridge.fhir.FhirMapper;
import se.carebridge.fhir.FhirOperationOutcomeFactory;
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

    @Inject
    FhirMapper fhirMapper;

    @Inject
    FhirOperationOutcomeFactory outcomeFactory;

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
            return Response.serverError()
                .type("application/fhir+json")
                .entity(fhirMapper.toJson(
                    outcomeFactory.fromStatus(500)))
                .build();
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

package se.carebridge.error;

import io.quarkus.hibernate.validator.runtime.jaxrs.ResteasyReactiveViolationException;

import jakarta.inject.Inject;
import se.carebridge.fhir.FhirMapper;
import se.carebridge.fhir.FhirOperationOutcomeFactory;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.UriInfo;
import jakarta.ws.rs.ext.ExceptionMapper;
import jakarta.ws.rs.ext.Provider;
import jakarta.annotation.Priority;

import java.util.LinkedHashMap;
import java.util.Map;

@Provider
@Priority(1)
public class ValidationProblemMapper
        implements ExceptionMapper<ResteasyReactiveViolationException> {

    @Inject
    FhirMapper fhirMapper;

    @Inject
    FhirOperationOutcomeFactory outcomeFactory;

    @Context
    UriInfo uriInfo;

    @Override
    public Response toResponse(
            ResteasyReactiveViolationException exception) {

        String path = uriInfo.getRequestUri().getRawPath();

        if (path.equals("/fhir") || path.startsWith("/fhir/")) {
            return Response.status(400)
                .type("application/fhir+json")
                .entity(fhirMapper.toJson(
                    outcomeFactory.fromStatus(400)))
                .build();
        }

        var errors = exception.getConstraintViolations()
            .stream()
            .map(violation -> Map.of(
                "field", violation.getPropertyPath().toString(),
                "message", "Invalid value."
            ))
            .distinct()
            .sorted(java.util.Comparator.comparing(
                error -> error.get("field")))
            .toList();

        Map<String, Object> problem = new LinkedHashMap<>();

        problem.put("type", "about:blank");
        problem.put("title", "Bad Request");
        problem.put("status", 400);
        problem.put("detail", "Request validation failed.");
        problem.put("instance",
            uriInfo.getRequestUri().getRawPath());
        problem.put("errors", errors);

        return Response.status(400)
            .type("application/problem+json")
            .entity(problem)
            .build();
    }
}

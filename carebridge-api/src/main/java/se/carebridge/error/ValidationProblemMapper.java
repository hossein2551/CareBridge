package se.carebridge.error;

import io.quarkus.hibernate.validator.runtime.jaxrs.ResteasyReactiveViolationException;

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

    @Context
    UriInfo uriInfo;

    @Override
    public Response toResponse(
            ResteasyReactiveViolationException exception) {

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

package se.carebridge.fhir;

import jakarta.annotation.Priority;
import jakarta.inject.Inject;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerResponseContext;
import jakarta.ws.rs.container.ContainerResponseFilter;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.ext.Provider;

@Provider
@Priority(Priorities.ENTITY_CODER)
public class FhirErrorResponseFilter
        implements ContainerResponseFilter {

    private static final MediaType FHIR_JSON =
        MediaType.valueOf("application/fhir+json");

    @Inject
    FhirMapper mapper;

    @Inject
    FhirOperationOutcomeFactory outcomeFactory;

    @Override
    public void filter(
            ContainerRequestContext request,
            ContainerResponseContext response) {

        String path = request.getUriInfo()
            .getRequestUri().getRawPath();

        if (!path.equals("/fhir") &&
                !path.startsWith("/fhir/")) {
            return;
        }

        response.getHeaders().putSingle(
            "Cache-Control", "no-store");

        response.getHeaders().putSingle(
            "Referrer-Policy", "no-referrer");

        int status = response.getStatus();

        if (status < 400 || status > 599) {
            return;
        }

        String body = mapper.toJson(
            outcomeFactory.fromStatus(status));

        response.setEntity(
            body,
            new java.lang.annotation.Annotation[0],
            FHIR_JSON);

        response.getHeaders().remove("Content-Length");
        response.getHeaders().remove("Content-Encoding");
        response.getHeaders().remove("ETag");

    }
}

package se.carebridge;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

@jakarta.annotation.security.PermitAll
@Path("/hello")
@Tag(name = "Diagnostics")
public class GreetingResource {

    @GET
    @Produces(MediaType.TEXT_PLAIN)
    @org.eclipse.microprofile.openapi.annotations.security.SecurityRequirements
    @Operation(
        operationId = "GreetingResource.hello",
        summary = "Get a public diagnostic greeting"
    )
    public String hello() {
        return "Hello from Quarkus REST";
    }
}

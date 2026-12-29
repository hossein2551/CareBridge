package se.carebridge.healthcare;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import jakarta.inject.Inject;
import jakarta.annotation.security.RolesAllowed;
import se.carebridge.patient.PatientService;
import se.carebridge.patient.dto.PatientResponse;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import se.carebridge.healthcare.dto.HealthcareUnitRequest;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;

import java.net.URI;
import java.util.List;

@Path("/api/healthcare-units")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed({"ADMIN", "DOCTOR", "NURSE"})
@Tag(name = "Healthcare Units")
public class HealthcareUnitResource {

    @Inject
    HealthcareUnitService healthcareUnitService;

    @GET
    @Operation(
        operationId = "HealthcareUnitResource.getAllUnits",
        summary = "List healthcare units"
    )
    public List<HealthcareUnitResponse> getAllUnits() {
        return healthcareUnitService.getAllUnits();
    }

    @GET
    @Path("/search")
    @Operation(
        operationId = "HealthcareUnitResource.searchByCity",
        summary = "Search healthcare units by city"
    )
    public List<HealthcareUnitResponse> searchByCity(
            @QueryParam("city") String city) {

        if (city == null || city.isBlank()) {
            throw new BadRequestException("City is required");
        }

        return healthcareUnitService.searchByCity(city);
    }

    @GET
    @Path("/{id}")
    @Operation(
        operationId = "HealthcareUnitResource.getUnitById",
        summary = "Get healthcare unit by ID"
    )
    public HealthcareUnitResponse getUnitById(@PathParam("id") Long id) {
        return healthcareUnitService.getUnitById(id);
    }

    @POST
    @RolesAllowed("ADMIN")
    @Operation(
        operationId = "HealthcareUnitResource.createUnit",
        summary = "Create a healthcare unit"
    )

    @APIResponse(
        responseCode = "201",
        description = "Healthcare unit created",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = HealthcareUnitResponse.class)
        )
    )
    public Response createUnit(@Valid HealthcareUnitRequest request) {
        HealthcareUnitResponse saved = healthcareUnitService.createUnit(request);

        return Response.created(
            URI.create("/api/healthcare-units/" + saved.id())
        ).entity(saved).build();
    }

    @Inject
    PatientService patientService;

    @GET
    @Path("/{id}/patients")
    @Operation(
        operationId = "HealthcareUnitResource.getPatientsByUnit",
        summary = "List accessible patients in a healthcare unit"
    )
    public List<PatientResponse> getPatientsByUnit(
            @PathParam("id") Long id) {
        return patientService.getPatientsByHealthcareUnit(id);
    }
}
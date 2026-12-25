package se.carebridge.patient;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import jakarta.inject.Inject;
import jakarta.annotation.security.RolesAllowed;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import java.net.URI;
import java.util.List;
import se.carebridge.patient.dto.PatientRequest;
import se.carebridge.patient.dto.PatientResponse;

@Path("/api/patients")
@RolesAllowed({ "ADMIN", "DOCTOR", "NURSE" })
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@Tag(name = "Patients")
public class PatientResource {

  @Inject
  PatientService patientService;

  @GET
  @Operation(
        operationId = "PatientResource.getAllPatients",
        summary = "List accessible patients"
    )
  public List<PatientResponse> getAllPatients() {
    return patientService.getAllPatients();
  }

  @GET
  @Path("/{id}")
  @Operation(
        operationId = "PatientResource.getPatientById",
        summary = "Get patient by ID"
    )
  public PatientResponse getPatientById(@PathParam("id") Long id) {
    return patientService.getPatientById(id);
  }

  @POST
  @RolesAllowed({ "ADMIN", "DOCTOR" })
  @Operation(
        operationId = "PatientResource.createPatient",
        summary = "Create a patient"
    )

    @APIResponse(
        responseCode = "201",
        description = "Patient created",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = PatientResponse.class)
        )
    )
  public Response createPatient(@Valid PatientRequest request) {
    PatientResponse saved = patientService.createPatient(request);

    return Response.created(
        URI.create("/api/patients/" + saved.id())).entity(saved).build();
  }

  @PUT
  @Path("/{id}")
  @RolesAllowed({ "ADMIN", "DOCTOR" })
  @Operation(
        operationId = "PatientResource.updatePatient",
        summary = "Update an existing patient"
    )
  public PatientResponse updatePatient(
      @PathParam("id") Long id,
      @Valid PatientRequest request) {
    return patientService.updatePatient(id, request);
  }

  @DELETE
  @Path("/{id}")
  @RolesAllowed("ADMIN")
  @Operation(
        operationId = "PatientResource.deletePatient",
        summary = "Delete a patient"
    )

    @APIResponse(
        responseCode = "204",
        description = "Patient deleted"
    )
    @APIResponse(
        responseCode = "404",
        description = "Patient not found"
    )
  public Response deletePatient(@PathParam("id") Long id) {
    boolean deleted = patientService.deletePatient(id);

    if (!deleted) {
      throw new NotFoundException("Patient not found");
    }

    return Response.noContent().build();
  }

  @GET
  @Path("/search")
  @Operation(
        operationId = "PatientResource.searchPatients",
        summary = "Search patients by name"
    )
  public List<PatientResponse> searchPatients(
      @QueryParam("name") String name) {

    if (name == null || name.isBlank()) {
      throw new BadRequestException("Search name is required");
    }

    return patientService.searchPatients(name);
  }

  @GET
  @Path("/page")
  @Operation(
        operationId = "PatientResource.getPatientsPage",
        summary = "List patients with pagination"
    )
  public se.carebridge.patient.dto.PatientPageResponse getPatientsPage(
      @QueryParam("page") @DefaultValue("0") int page,
      @QueryParam("size") @DefaultValue("10") int size) {

    return patientService.getPatientsPage(page, size);
  }

  @GET
  @Path("/search/page")
  @Operation(
        operationId = "PatientResource.searchPatientsPage",
        summary = "Search patients with pagination"
    )
  public se.carebridge.patient.dto.PatientPageResponse searchPatientsPage(
      @QueryParam("name") @DefaultValue("") String name,
      @QueryParam("page") @DefaultValue("0") int page,
      @QueryParam("size") @DefaultValue("10") int size) {

    return patientService.searchPatientsPage(name, page, size);
  }

  @GET
  @Path("/filter/page")
  @Operation(
        operationId = "PatientResource.filterPatientsPage",
        summary = "Filter patients by name and healthcare unit"
    )
  public se.carebridge.patient.dto.PatientPageResponse filterPatientsPage(
      @QueryParam("name") @DefaultValue("") String name,
      @QueryParam("healthcareUnitId") Long healthcareUnitId,
      @QueryParam("page") @DefaultValue("0") int page,
      @QueryParam("size") @DefaultValue("10") int size) {

    return patientService.filterPatientsPage(
        name, healthcareUnitId, page, size);
  }
}
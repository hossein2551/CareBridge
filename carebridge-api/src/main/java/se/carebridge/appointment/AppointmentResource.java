
package se.carebridge.appointment;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.validation.Valid;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import se.carebridge.appointment.dto.AppointmentRequest;
import se.carebridge.appointment.dto.AppointmentResponse;
import se.carebridge.appointment.dto.AppointmentPageResponse;

import java.time.LocalDate;
import java.util.List;

@Path("/api/appointments")
@Produces(MediaType.APPLICATION_JSON)
@Consumes(MediaType.APPLICATION_JSON)
@RolesAllowed({ "ADMIN", "DOCTOR", "NURSE" })
@Tag(name = "Appointments")
public class AppointmentResource {

  @Inject
  AppointmentService appointmentService;

  // Get all appointments
  @GET
  @Operation(
        operationId = "AppointmentResource.getAllAppointments",
        summary = "List accessible appointments"
    )
  public List<AppointmentResponse> getAllAppointments() {
    return appointmentService.getAllAppointments();
  }

  // Search, filter and paginate appointments
  @GET
  @Path("/filter/page")
  @Operation(
        operationId = "AppointmentResource.filterAppointmentsPage",
        summary = "Filter and paginate appointments"
    )
  public AppointmentPageResponse filterAppointmentsPage(
      @QueryParam("patientName") @DefaultValue("") String patientName,
      @QueryParam("healthcareUnitId") Long healthcareUnitId,
      @QueryParam("status") AppointmentStatus status,
      @QueryParam("page") @DefaultValue("0") int page,
      @QueryParam("size") @DefaultValue("10") int size) {

    return appointmentService.filterAppointmentsPage(
        patientName,
        healthcareUnitId,
        status,
        page,
        size);
  }

  // Get booked times for a healthcare unit on a given date
  @GET
  @Path("/booked-times")
  @Operation(
        operationId = "AppointmentResource.getBookedTimes",
        summary = "Get booked times for a healthcare unit and date"
    )
  public List<String> getBookedTimes(
      @QueryParam("healthcareUnitId") Long healthcareUnitId,
      @QueryParam("date") LocalDate date) {

    if (healthcareUnitId == null || date == null) {
      throw new BadRequestException(
          "healthcareUnitId and date are required");
    }

    return appointmentService.getBookedTimes(
        healthcareUnitId,
        date);
  }

  // Get appointment history for a specific patient
  @GET
  @Path("/patient/{patientId}")
  @Operation(
        operationId = "AppointmentResource.getAppointmentsByPatient",
        summary = "Get appointment history for a patient"
    )
  public List<AppointmentResponse> getAppointmentsByPatient(
      @PathParam("patientId") Long patientId) {

    return appointmentService.getAppointmentsByPatient(patientId);
  }


  // Get appointment by ID
  @GET
  @Path("/{id}")
  @Operation(
        operationId = "AppointmentResource.getAppointmentById",
        summary = "Get appointment by ID"
    )
  public AppointmentResponse getAppointmentById(
      @PathParam("id") Long id) {

    return appointmentService.getAppointmentById(id);
  }

  // Create new appointment
  @POST
  @RolesAllowed({ "ADMIN", "DOCTOR" })
  @Operation(
        operationId = "AppointmentResource.createAppointment",
        summary = "Create an appointment"
    )

    @APIResponse(
        responseCode = "201",
        description = "Appointment created",
        content = @Content(
            mediaType = "application/json",
            schema = @Schema(implementation = AppointmentResponse.class)
        )
    )
  public Response createAppointment(
      @Valid AppointmentRequest request) {

    AppointmentResponse appointment = appointmentService.createAppointment(request);

    return Response.status(Response.Status.CREATED)
        .entity(appointment)
        .build();
  }

  // Update appointment status
  @PATCH
  @Path("/{id}/status")
  @RolesAllowed({ "ADMIN", "DOCTOR" })
  @Operation(
        operationId = "AppointmentResource.updateAppointmentStatus",
        summary = "Update appointment status"
    )
  public AppointmentResponse updateAppointmentStatus(
      @PathParam("id") Long id,
      AppointmentStatus newStatus) {

    return appointmentService.updateAppointmentStatus(
        id,
        newStatus);
  }
}

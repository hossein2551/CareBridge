package se.carebridge.fhir;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import se.carebridge.patient.PatientService;
import se.carebridge.healthcare.HealthcareUnitService;
import se.carebridge.security.HealthcareAccessService;

import java.util.Map;

@Path("/fhir")
@Produces("application/fhir+json")
@RolesAllowed({"ADMIN", "DOCTOR", "NURSE"})
@Tag(name = "FHIR R4")
public class FhirResource {

    @Inject
    PatientService patientService;

    @Inject
    HealthcareUnitService healthcareUnitService;

    @Inject
    HealthcareAccessService accessService;

    @Inject
    se.carebridge.appointment.AppointmentService appointmentService;

    @Inject
    FhirMapper mapper;

    @GET
    @Path("/Patient/{id}")
    @Operation(
        operationId = "FhirResource.patient",
        summary = "Read a FHIR Patient resource"
    )
    public Map<String, Object> patient(@PathParam("id") Long id) {
        validateId(id);
        return mapper.toPatient(patientService.getPatientById(id));
    }

    @GET
    @Path("/Organization/{id}")
    @Operation(
        operationId = "FhirResource.organization",
        summary = "Read a FHIR Organization resource"
    )
    public Map<String, Object> organization(@PathParam("id") Long id) {
        validateId(id);
        accessService.requireUnitAccess(id);
        return mapper.toOrganization(
            healthcareUnitService.getUnitById(id)
        );
    }

    @GET
    @Path("/metadata")
    @jakarta.annotation.security.PermitAll
    @org.eclipse.microprofile.openapi.annotations.security.SecurityRequirements
    @Operation(
        operationId = "FhirResource.metadata",
        summary = "Get the public FHIR capability statement"
    )
    public Map<String, Object> metadata() {
        return Map.of(
            "resourceType", "CapabilityStatement",
            "status", "active",
            "date", "2026-12-23",
            "kind", "capability",
            "fhirVersion", "4.0.1",
            "format", java.util.List.of("json"),
            "software", Map.of(
                "name", "CareBridge",
                "version", "2.0"
            ),
            "rest", java.util.List.of(Map.of(
                "mode", "server",
                "resource", java.util.List.of(
                    readCapability("Patient"),
                    readCapability("Organization"), readCapability("Appointment")
                )
            ))
        );
    }

    private Map<String, Object> readCapability(String type) {
        return Map.of(
            "type", type,
            "interaction", java.util.List.of(
                Map.of("code", "read")
            )
        );
    }

    @GET
    @Path("/Appointment/{id}")
    @Operation(
        operationId = "FhirResource.appointment",
        summary = "Read a FHIR Appointment resource"
    )
    public Map<String, Object> appointment(@PathParam("id") Long id) {
        validateId(id);
        return mapper.toAppointment(
            appointmentService.getAppointmentById(id)
        );
    }

    private void validateId(Long id) {
        if (id == null || id <= 0) {
            throw new BadRequestException("Invalid resource ID");
        }
    }
}

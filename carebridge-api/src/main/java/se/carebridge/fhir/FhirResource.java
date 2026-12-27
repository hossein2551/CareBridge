package se.carebridge.fhir;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.enums.SchemaType;
import org.eclipse.microprofile.openapi.annotations.enums.ParameterIn;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.parameters.Parameter;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;

import jakarta.annotation.security.RolesAllowed;
import jakarta.annotation.security.PermitAll;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;

import org.hl7.fhir.r4.model.CapabilityStatement;
import org.hl7.fhir.r4.model.Enumerations;
import org.hl7.fhir.r4.model.DateTimeType;

import se.carebridge.patient.PatientService;
import se.carebridge.healthcare.HealthcareUnitService;
import se.carebridge.security.HealthcareAccessService;
import se.carebridge.appointment.AppointmentService;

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
    AppointmentService appointmentService;

    @Inject
    FhirMapper mapper;

    @GET
    @Path("/Patient/{id}")
    @Operation(
        operationId = "FhirResource.patient",
        summary = "Read a FHIR Patient resource"
    )
    @APIResponse(
        responseCode = "200",
        description = "FHIR R4 Patient resource",
        content = @Content(
            mediaType = "application/fhir+json",
            schema = @Schema(
                type = SchemaType.OBJECT,
                description = "FHIR R4 Patient JSON representation"
            )
        )
    )
    public String patient(@PathParam("id") Long id) {
        validateId(id);

        return mapper.toJson(
            mapper.toPatientResource(
                patientService.getPatientById(id)));
    }

    @GET
    @Path("/Organization/{id}")
    @Operation(
        operationId = "FhirResource.organization",
        summary = "Read a FHIR Organization resource"
    )
    @APIResponse(
        responseCode = "200",
        description = "FHIR R4 Organization resource",
        content = @Content(
            mediaType = "application/fhir+json",
            schema = @Schema(
                type = SchemaType.OBJECT,
                description = "FHIR R4 Organization JSON representation"
            )
        )
    )
    public String organization(@PathParam("id") Long id) {
        validateId(id);
        accessService.requireUnitAccess(id);

        return mapper.toJson(
            mapper.toOrganizationResource(
                healthcareUnitService.getUnitById(id)));
    }

    @GET
    @Path("/Appointment/{id}")
    @Operation(
        operationId = "FhirResource.appointment",
        summary = "Read a FHIR Appointment resource"
    )
    @APIResponse(
        responseCode = "200",
        description = "FHIR R4 Appointment resource",
        content = @Content(
            mediaType = "application/fhir+json",
            schema = @Schema(
                type = SchemaType.OBJECT,
                description = "FHIR R4 Appointment JSON representation"
            )
        )
    )
    public String appointment(@PathParam("id") Long id) {
        validateId(id);

        return mapper.toJson(
            mapper.toAppointmentResource(
                appointmentService.getAppointmentById(id)));
    }

    @GET
    @Path("/metadata")
    @PermitAll
    @org.eclipse.microprofile.openapi.annotations.security.SecurityRequirements
    @Operation(
        operationId = "FhirResource.metadata",
        summary = "Get the public FHIR capability statement"
    )
    @APIResponse(
        responseCode = "200",
        description = "FHIR R4 CapabilityStatement resource",
        content = @Content(
            mediaType = "application/fhir+json",
            schema = @Schema(
                type = SchemaType.OBJECT,
                description = "FHIR R4 CapabilityStatement JSON representation"
            )
        )
    )
    public String metadata() {
        var capability = new CapabilityStatement();

        capability.setStatus(
            Enumerations.PublicationStatus.ACTIVE);

        capability.setDateElement(
            new DateTimeType("2026-12-23"));

        capability.setKind(
            CapabilityStatement.CapabilityStatementKind.CAPABILITY);

        capability.setFhirVersion(
            Enumerations.FHIRVersion._4_0_1);

        capability.addFormat("json");

        capability.getSoftware()
            .setName("CareBridge")
            .setVersion("2.0");

        var rest = capability.addRest()
            .setMode(
                CapabilityStatement.RestfulCapabilityMode.SERVER);

        addReadCapability(rest, "Patient");
        addReadCapability(rest, "Organization");
        addReadCapability(rest, "Appointment");

        return mapper.toJson(capability);
    }

    private void addReadCapability(
            CapabilityStatement.CapabilityStatementRestComponent rest,
            String type) {

        var resource = rest.addResource().setType(type);

        resource.setProfile(
            "https://carebridge.example/fhir/StructureDefinition/carebridge-"
                + type.toLowerCase(java.util.Locale.ROOT));

        resource.addInteraction().setCode(
            CapabilityStatement.TypeRestfulInteraction.READ);

        resource.addInteraction().setCode(
            CapabilityStatement.TypeRestfulInteraction.SEARCHTYPE);

        addSearchParameter(resource, "_id", "token",
            "Exact positive numeric resource identifier.");

        addSearchParameter(resource, "_count", "number",
            "Page size between 1 and 100. Default: 20.");

        addSearchParameter(resource, "_offset", "number",
            "CareBridge-specific offset pagination. Default: 0. Maximum: 1000000.");

        switch (type) {
            case "Patient" -> {
                addSearchParameter(resource, "name", "string",
                    "Case-insensitive prefix search.");
                addSearchParameter(resource, "family", "string",
                    "Case-insensitive family name prefix.");
                addSearchParameter(resource, "given", "string",
                    "Case-insensitive given name prefix.");
                addSearchParameter(resource, "birthdate", "date",
                    "Exact birth year in YYYY format.");
                addSearchParameter(resource, "organization", "reference",
                    "Positive numeric ID or relative Organization reference.");
            }

            case "Organization" -> {
                addSearchParameter(resource, "name", "string",
                    "Case-insensitive prefix search.");
                addSearchParameter(resource, "identifier", "token",
                    "Exact identifier value without an identifier system.");
                addSearchParameter(resource, "address-city", "string",
                    "Case-insensitive city prefix.");
            }

            case "Appointment" -> {
                addSearchParameter(resource, "patient", "reference",
                    "Positive numeric ID or relative Patient reference.");
                addSearchParameter(resource, "status", "token",
                    "Supported values: booked, fulfilled, cancelled.");
                addSearchParameter(resource, "date", "date",
                    "Appointment start date in YYYY-MM-DD format using the configured local time zone.");
            }

            default -> throw new IllegalStateException(
                "Unsupported FHIR resource type");
        }
    }

    private void addSearchParameter(
            CapabilityStatement.CapabilityStatementRestResourceComponent resource,
            String name,
            String type,
            String documentation) {

        resource.addSearchParam()
            .setName(name)
            .setType(Enumerations.SearchParamType.fromCode(type))
            .setDocumentation(documentation);
    }

    private void validateId(Long id) {
        if (id == null || id <= 0) {
            throw new BadRequestException("Invalid resource ID");
        }
    }

    @jakarta.inject.Inject
    FhirSearchBundleFactory searchBundleFactory;

    @jakarta.inject.Inject
    FhirSearchConfiguration searchConfiguration;

    @jakarta.ws.rs.GET
    @jakarta.ws.rs.Path("/Patient")
    @APIResponse(
        responseCode = "200",
        description = "FHIR R4 Bundle resource",
        content = @Content(
            mediaType = "application/fhir+json",
            schema = @Schema(
                type = SchemaType.OBJECT,
                description = "FHIR R4 Bundle JSON representation"
            )
        )
    )
    @Operation(
        operationId = "FhirResource.searchPatients",
        summary = "Search FHIR resources"
    )
    @Parameter(
        name = "_id",
        in = ParameterIn.QUERY,
        description = "Exact positive numeric resource ID.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "name",
        in = ParameterIn.QUERY,
        description = "Case-insensitive name prefix.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "family",
        in = ParameterIn.QUERY,
        description = "Case-insensitive family name prefix.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "given",
        in = ParameterIn.QUERY,
        description = "Case-insensitive given name prefix.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "birthdate",
        in = ParameterIn.QUERY,
        description = "Birth year in YYYY format.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "organization",
        in = ParameterIn.QUERY,
        description = "Numeric ID or relative Organization reference.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "_count",
        in = ParameterIn.QUERY,
        description = "Page size: 1 to 100. Default: 20.",
        required = false,
        schema = @Schema(type = SchemaType.INTEGER)
    )
    @Parameter(
        name = "_offset",
        in = ParameterIn.QUERY,
        description = "CareBridge pagination offset: 0 to 1000000.",
        required = false,
        schema = @Schema(type = SchemaType.INTEGER)
    )
    public String searchPatients(
            @jakarta.ws.rs.core.Context
            jakarta.ws.rs.core.UriInfo uriInfo) {

        var parameters = uriInfo.getQueryParameters();

        FhirSearchParameters.validate(
            parameters,
            java.util.Set.of(
                "_id", "name", "family", "given",
                "birthdate", "organization",
                "_count", "_offset"));

        var page = patientService.searchFhirPatients(
            FhirSearchParameters.id(
                parameters.getFirst("_id")),
            parameters.getFirst("name"),
            parameters.getFirst("family"),
            parameters.getFirst("given"),
            FhirSearchParameters.birthYear(
                parameters.getFirst("birthdate")),
            FhirSearchParameters.reference(
                parameters.getFirst("organization"),
                "Organization"),
            FhirSearchParameters.offset(
                parameters.getFirst("_offset")),
            FhirSearchParameters.count(
                parameters.getFirst("_count")));

        return mapper.toJson(
            searchBundleFactory.create(
                page,
                mapper::toPatientResource,
                searchConfiguration.baseUri(),
                "Patient",
                parameters));
    }

    @jakarta.ws.rs.GET
    @jakarta.ws.rs.Path("/Organization")
    @APIResponse(
        responseCode = "200",
        description = "FHIR R4 Bundle resource",
        content = @Content(
            mediaType = "application/fhir+json",
            schema = @Schema(
                type = SchemaType.OBJECT,
                description = "FHIR R4 Bundle JSON representation"
            )
        )
    )
    @Operation(
        operationId = "FhirResource.searchOrganizations",
        summary = "Search FHIR resources"
    )
    @Parameter(
        name = "_id",
        in = ParameterIn.QUERY,
        description = "Exact positive numeric resource ID.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "name",
        in = ParameterIn.QUERY,
        description = "Case-insensitive name prefix.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "identifier",
        in = ParameterIn.QUERY,
        description = "Exact identifier value.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "address-city",
        in = ParameterIn.QUERY,
        description = "Case-insensitive city prefix.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "_count",
        in = ParameterIn.QUERY,
        description = "Page size: 1 to 100. Default: 20.",
        required = false,
        schema = @Schema(type = SchemaType.INTEGER)
    )
    @Parameter(
        name = "_offset",
        in = ParameterIn.QUERY,
        description = "CareBridge pagination offset: 0 to 1000000.",
        required = false,
        schema = @Schema(type = SchemaType.INTEGER)
    )
    public String searchOrganizations(
            @jakarta.ws.rs.core.Context
            jakarta.ws.rs.core.UriInfo uriInfo) {

        var parameters = uriInfo.getQueryParameters();

        FhirSearchParameters.validate(
            parameters,
            java.util.Set.of(
                "_id", "name", "identifier",
                "address-city", "_count", "_offset"));

        var page = healthcareUnitService.searchFhirOrganizations(
            FhirSearchParameters.id(
                parameters.getFirst("_id")),
            parameters.getFirst("name"),
            FhirSearchParameters.organizationIdentifier(
                parameters.getFirst("identifier")),
            parameters.getFirst("address-city"),
            FhirSearchParameters.offset(
                parameters.getFirst("_offset")),
            FhirSearchParameters.count(
                parameters.getFirst("_count")));

        return mapper.toJson(
            searchBundleFactory.create(
                page,
                mapper::toOrganizationResource,
                searchConfiguration.baseUri(),
                "Organization",
                parameters));
    }

    @jakarta.ws.rs.GET
    @jakarta.ws.rs.Path("/Appointment")
    @APIResponse(
        responseCode = "200",
        description = "FHIR R4 Bundle resource",
        content = @Content(
            mediaType = "application/fhir+json",
            schema = @Schema(
                type = SchemaType.OBJECT,
                description = "FHIR R4 Bundle JSON representation"
            )
        )
    )
    @Operation(
        operationId = "FhirResource.searchAppointments",
        summary = "Search FHIR resources"
    )
    @Parameter(
        name = "_id",
        in = ParameterIn.QUERY,
        description = "Exact positive numeric resource ID.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "patient",
        in = ParameterIn.QUERY,
        description = "Numeric ID or relative Patient reference.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "status",
        in = ParameterIn.QUERY,
        description = "booked, fulfilled or cancelled.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "date",
        in = ParameterIn.QUERY,
        description = "Local appointment start date in YYYY-MM-DD format.",
        required = false,
        schema = @Schema(type = SchemaType.STRING)
    )
    @Parameter(
        name = "_count",
        in = ParameterIn.QUERY,
        description = "Page size: 1 to 100. Default: 20.",
        required = false,
        schema = @Schema(type = SchemaType.INTEGER)
    )
    @Parameter(
        name = "_offset",
        in = ParameterIn.QUERY,
        description = "CareBridge pagination offset: 0 to 1000000.",
        required = false,
        schema = @Schema(type = SchemaType.INTEGER)
    )
    public String searchAppointments(
            @jakarta.ws.rs.core.Context
            jakarta.ws.rs.core.UriInfo uriInfo) {

        var parameters = uriInfo.getQueryParameters();

        FhirSearchParameters.validate(
            parameters,
            java.util.Set.of(
                "_id", "patient", "status",
                "date", "_count", "_offset"));

        var page = appointmentService.searchFhirAppointments(
            FhirSearchParameters.id(
                parameters.getFirst("_id")),
            FhirSearchParameters.reference(
                parameters.getFirst("patient"),
                "Patient"),
            FhirSearchParameters.appointmentStatus(
                parameters.getFirst("status")),
            FhirSearchParameters.dateFrom(
                parameters.getFirst("date")),
            FhirSearchParameters.dateTo(
                parameters.getFirst("date")),
            FhirSearchParameters.offset(
                parameters.getFirst("_offset")),
            FhirSearchParameters.count(
                parameters.getFirst("_count")));

        return mapper.toJson(
            searchBundleFactory.create(
                page,
                mapper::toAppointmentResource,
                searchConfiguration.baseUri(),
                "Appointment",
                parameters));
    }
}

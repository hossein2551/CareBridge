package se.carebridge.audit;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.*;
import jakarta.ws.rs.core.MediaType;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

@Path("/api/audit/events")
@Produces(MediaType.APPLICATION_JSON)
@RolesAllowed("ADMIN")
@Tag(name = "Audit Events")
public class AuditEventResource {

    @Inject
    AuditEventRepository repository;

    @GET
    @Operation(
        operationId = "AuditEventResource.recent",
        summary = "List recent audit events"
    )
    public List<AuditEventResponse> recent(
            @QueryParam("offset") @DefaultValue("0") int offset,
            @QueryParam("limit") @DefaultValue("20") int limit) {

        return read(() -> repository.findRecent(offset, limit));
    }

    @GET
    @Path("/{eventId}")
    @Operation(
        operationId = "AuditEventResource.byEventId",
        summary = "Get audit event by event ID"
    )
    public AuditEventResponse byEventId(
            @PathParam("eventId") String eventId) {

        UUID id;

        try {
            id = UUID.fromString(eventId);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException("Invalid event ID");
        }

        return repository.findByEventId(id)
            .map(AuditEventResponse::from)
            .orElseThrow(NotFoundException::new);
    }

    @GET
    @Path("/aggregate")
    @Operation(
        operationId = "AuditEventResource.byAggregate",
        summary = "Find audit events by aggregate"
    )
    public List<AuditEventResponse> byAggregate(
            @QueryParam("type") String type,
            @QueryParam("id") Long id,
            @QueryParam("offset") @DefaultValue("0") int offset,
            @QueryParam("limit") @DefaultValue("20") int limit) {

        return read(() ->
            repository.findByAggregate(type, id, offset, limit)
        );
    }

    @GET
    @Path("/type")
    @Operation(
        operationId = "AuditEventResource.byType",
        summary = "Find audit events by event type"
    )
    public List<AuditEventResponse> byType(
            @QueryParam("eventType") String eventType,
            @QueryParam("offset") @DefaultValue("0") int offset,
            @QueryParam("limit") @DefaultValue("20") int limit) {

        return read(() ->
            repository.findByEventType(eventType, offset, limit)
        );
    }

    @GET
    @Path("/healthcare-unit")
    @Operation(
        operationId = "AuditEventResource.byHealthcareUnit",
        summary = "Find audit events by healthcare unit"
    )
    public List<AuditEventResponse> byHealthcareUnit(
            @QueryParam("id") Long id,
            @QueryParam("offset") @DefaultValue("0") int offset,
            @QueryParam("limit") @DefaultValue("20") int limit) {

        return read(() ->
            repository.findByHealthcareUnit(id, offset, limit)
        );
    }

    @GET
    @Path("/time-range")
    @Operation(
        operationId = "AuditEventResource.byTimeRange",
        summary = "Find audit events within a time range"
    )
    public List<AuditEventResponse> byTimeRange(
            @QueryParam("from") String from,
            @QueryParam("to") String to,
            @QueryParam("offset") @DefaultValue("0") int offset,
            @QueryParam("limit") @DefaultValue("20") int limit) {

        if (from == null || to == null) {
            throw new BadRequestException("Time range is required");
        }

        try {
            Instant start = Instant.parse(from);
            Instant end = Instant.parse(to);

            return read(() ->
                repository.findByRecordedAtBetween(
                    start, end, offset, limit
                )
            );
        } catch (DateTimeParseException e) {
            throw new BadRequestException("Invalid timestamp");
        }
    }

    private List<AuditEventResponse> read(
            Supplier<List<AuditEventEntity>> query) {

        try {
            return query.get()
                .stream()
                .map(AuditEventResponse::from)
                .toList();
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        }
    }
}

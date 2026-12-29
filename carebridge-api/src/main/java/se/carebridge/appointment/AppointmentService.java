package se.carebridge.appointment;

import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.quarkus.hibernate.orm.panache.PanacheQuery;
import io.quarkus.panache.common.Page;
import io.quarkus.panache.common.Sort;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.NotFoundException;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import se.carebridge.appointment.dto.AppointmentPageResponse;
import se.carebridge.appointment.dto.AppointmentRequest;
import se.carebridge.appointment.dto.AppointmentResponse;
import se.carebridge.healthcare.HealthcareUnitEntity;
import se.carebridge.patient.PatientEntity;
import se.carebridge.security.HealthcareAccessService;
import se.carebridge.outbox.OutboxService;
@ApplicationScoped
public class AppointmentService {

    private static final String DOUBLE_BOOKING_MESSAGE =
        "This healthcare unit already has an appointment at the selected time";

    private static final String DOUBLE_BOOKING_INDEX =
        "uq_appointments_scheduled_unit_time";

    @Inject
    HealthcareAccessService accessService;

    @Inject
    OutboxService outboxService;

    private String resolveTimeZone(AppointmentRequest request) {
        String configuredZone =
            org.eclipse.microprofile.config.ConfigProvider
                .getConfig()
                .getOptionalValue(
                    "carebridge.appointment.default-time-zone",
                    String.class
                )
                .orElse("Europe/Stockholm");

        String requestedZone = request.appointmentTimeZone();

        if (requestedZone != null &&
                !configuredZone.equals(requestedZone)) {
            throw new BadRequestException(
                "Appointment must use the configured time zone"
            );
        }

        return configuredZone;
    }

    private void validateTimeDetails(AppointmentRequest request) {
        if (request.appointmentEndTime() == null) {
            if (request.appointmentTimeZone() != null) {
                throw new BadRequestException(
                    "End time is required when a time zone is supplied"
                );
            }
            return;
        }

        if (!request.appointmentEndTime()
                .isAfter(request.appointmentTime())) {
            throw new BadRequestException(
                "End time must be after start time"
            );
        }

        java.time.ZoneId zone;

        try {
            zone = java.time.ZoneId.of(resolveTimeZone(request));
        } catch (java.time.DateTimeException e) {
            throw new BadRequestException("Invalid time zone");
        }

        var rules = zone.getRules();

        var startOffsets = rules.getValidOffsets(
            request.appointmentTime()
        );

        var endOffsets = rules.getValidOffsets(
            request.appointmentEndTime()
        );

        if (startOffsets.size() != 1 || endOffsets.size() != 1) {
            throw new BadRequestException(
                "Ambiguous or nonexistent local appointment time"
            );
        }

        var start = request.appointmentTime()
            .toInstant(startOffsets.get(0));

        var end = request.appointmentEndTime()
            .toInstant(endOffsets.get(0));

        if (!end.isAfter(start)) {
            throw new BadRequestException(
                "End instant must be after start instant"
            );
        }
    }

    private AppointmentResponse toResponse(AppointmentEntity entity) {
        return new AppointmentResponse(
            entity.id,
            entity.patient.id,
            entity.healthcareUnit.id,
            entity.appointmentTime,
            entity.status, entity.appointmentEndTime, entity.appointmentTimeZone
        );
    }

    private void requirePatientAccess(PatientEntity patient) {
        Long unitId = patient.healthcareUnit == null
            ? null
            : patient.healthcareUnit.id;

        if (accessService.isAdmin()) {
            return;
        }

        accessService.requireUnitAccess(unitId);
    }

    private void requireAppointmentAccess(AppointmentEntity appointment) {
        if (accessService.isAdmin()) {
            return;
        }

        accessService.requireUnitAccess(appointment.healthcareUnit.id);
        requirePatientAccess(appointment.patient);
    }

    private PanacheQuery<AppointmentEntity> findVisibleAppointments(
            String patientName,
            Long healthcareUnitId,
            AppointmentStatus status) {

        StringBuilder queryText = new StringBuilder("1 = 1");
        Map<String, Object> parameters = new HashMap<>();

        if (patientName != null && !patientName.isBlank()) {
            String search = "%" +
                patientName.trim().toLowerCase(Locale.ROOT) + "%";

            queryText.append(
                " AND (LOWER(patient.firstName) LIKE :patientName " +
                "OR LOWER(patient.lastName) LIKE :patientName)"
            );

            parameters.put("patientName", search);
        }

        if (healthcareUnitId != null) {
            if (HealthcareUnitEntity.findById(healthcareUnitId) == null) {
                throw new NotFoundException("Healthcare unit not found");
            }

            accessService.requireUnitAccess(healthcareUnitId);

            queryText.append(
                " AND healthcareUnit.id = :healthcareUnitId"
            );

            parameters.put("healthcareUnitId", healthcareUnitId);
        }

        if (status != null) {
            queryText.append(" AND status = :status");
            parameters.put("status", status);
        }

        if (!accessService.isAdmin()) {
            List<Long> allowedIds = accessService.getAllowedUnitIds();

            if (allowedIds.isEmpty()) {
                queryText.append(" AND 1 = 0");
            } else {
                queryText.append(
                    " AND healthcareUnit.id IN :allowedUnitIds" +
                    " AND patient.healthcareUnit.id IN :allowedUnitIds"
                );

                parameters.put("allowedUnitIds", allowedIds);
            }
        }

        return AppointmentEntity.<AppointmentEntity>find(
            queryText.toString(),
            Sort.by("appointmentTime"),
            parameters
        );
    }

    private WebApplicationException doubleBookingConflict() {
        return new WebApplicationException(
            Response.status(Response.Status.CONFLICT)
                .type(MediaType.TEXT_PLAIN)
                .entity(DOUBLE_BOOKING_MESSAGE)
                .build()
        );
    }

    private boolean isDoubleBookingConstraintViolation(Throwable error) {
        Throwable current = error;

        while (current != null) {
            if (current instanceof SQLException sqlException) {
                SQLException next = sqlException;

                while (next != null) {
                    if ("23P01".equals(next.getSQLState())
                        && next.getMessage() != null
                        && next.getMessage().contains(
                            "ex_appointments_scheduled_unit_overlap")) {
                    return true;
                }

                if ("23505".equals(next.getSQLState())
                            && next.getMessage() != null
                            && next.getMessage().contains(DOUBLE_BOOKING_INDEX)) {
                        return true;
                    }

                    next = next.getNextException();
                }
            }

            current = current.getCause();
        }

        return false;
    }

    public List<AppointmentResponse> getAllAppointments() {
        return findVisibleAppointments(null, null, null)
            .list()
            .stream()
            .map(this::toResponse)
            .toList();
    }

    public List<AppointmentResponse> getAppointmentsByPatient(Long patientId) {
        if (patientId == null || patientId <= 0) {
            throw new BadRequestException("A valid patient ID is required");
        }

        PatientEntity patient = PatientEntity.findById(patientId);

        if (patient == null) {
            throw new NotFoundException("Patient not found");
        }

        requirePatientAccess(patient);

        if (accessService.isAdmin()) {
            return AppointmentEntity.<AppointmentEntity>find(
                "patient.id = ?1 ORDER BY appointmentTime DESC",
                patientId
            )
            .list()
            .stream()
            .map(this::toResponse)
            .toList();
        }

        List<Long> allowedIds = accessService.getAllowedUnitIds();

        return AppointmentEntity.<AppointmentEntity>find(
            "patient.id = :patientId " +
            "AND healthcareUnit.id IN :allowedIds " +
            "ORDER BY appointmentTime DESC",
            Map.of(
                "patientId", patientId,
                "allowedIds", allowedIds
            )
        )
        .list()
        .stream()
        .map(this::toResponse)
        .toList();
    }

    public AppointmentResponse getAppointmentById(Long id) {
        AppointmentEntity appointment = AppointmentEntity.findById(id);

        if (appointment == null) {
            throw new NotFoundException("Appointment not found");
        }

        requireAppointmentAccess(appointment);

        return toResponse(appointment);
    }

    @Transactional
    public AppointmentResponse createAppointment(AppointmentRequest request) {
        validateTimeDetails(request);
        PatientEntity patient = PatientEntity.findById(request.patientId());

        if (patient == null) {
            throw new NotFoundException("Patient not found");
        }

        HealthcareUnitEntity unit =
            HealthcareUnitEntity.findById(request.healthcareUnitId(), jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);

        if (unit == null) {
            throw new NotFoundException("Healthcare unit not found");
        }

        requirePatientAccess(patient);
        accessService.requireUnitAccess(unit.id);

        if (!accessService.isAdmin()
                && !unit.id.equals(patient.healthcareUnit.id)) {
            throw new BadRequestException(
                "Patient must belong to the selected healthcare unit"
            );
        }

        long existingBookings = AppointmentEntity.count(
            "healthcareUnit.id = ?1 AND appointmentTime = ?2 AND status = ?3",
            request.healthcareUnitId(),
            request.appointmentTime(),
            AppointmentStatus.SCHEDULED
        );

        if (existingBookings > 0) {
            throw doubleBookingConflict();
        }

        AppointmentEntity appointment = new AppointmentEntity();
        appointment.patient = patient;
        appointment.healthcareUnit = unit;
        appointment.appointmentTime = request.appointmentTime();
        appointment.appointmentEndTime = request.appointmentEndTime();
        appointment.appointmentTimeZone =
            request.appointmentEndTime() == null
                ? null
                : resolveTimeZone(request);
        appointment.status = AppointmentStatus.SCHEDULED;

        try {
            appointment.persistAndFlush();
        } catch (RuntimeException error) {
            if (isDoubleBookingConstraintViolation(error)) {
                throw doubleBookingConflict();
            }

            throw error;
        }

        Map<String, Object> eventPayload =
            new java.util.LinkedHashMap<>();

        eventPayload.put("appointmentId", appointment.id);
        eventPayload.put("healthcareUnitId", unit.id);
        eventPayload.put("appointmentTime",
            appointment.appointmentTime.toString());
        eventPayload.put("status", appointment.status.name());

        if (appointment.appointmentEndTime != null &&
                appointment.appointmentTimeZone != null) {

            var zone = java.time.ZoneId.of(
                appointment.appointmentTimeZone);

            eventPayload.put("patientId", patient.id);

            eventPayload.put("appointmentStartUtc",
                appointment.appointmentTime.atZone(zone)
                    .toInstant().toString());

            eventPayload.put("appointmentEndUtc",
                appointment.appointmentEndTime.atZone(zone)
                    .toInstant().toString());
        }

        outboxService.createEvent(
            "Appointment",
            appointment.id,
            "AppointmentCreated",
            eventPayload
        );

        return toResponse(appointment);
    }

    @Transactional
    public AppointmentResponse updateAppointmentStatus(
            Long id,
            AppointmentStatus newStatus) {

        AppointmentEntity appointment = AppointmentEntity.findById(id);

        if (appointment == null) {
            throw new NotFoundException("Appointment not found");
        }

        requireAppointmentAccess(appointment);

        if (newStatus == null) {
            throw new BadRequestException(
                "Appointment status is required"
            );
        }

        if (appointment.status != AppointmentStatus.SCHEDULED) {
            throw new BadRequestException(
                "Only scheduled appointments can change status"
            );
        }

        if (newStatus == AppointmentStatus.SCHEDULED) {
            throw new BadRequestException(
                "Appointment is already scheduled"
            );
        }

        appointment.status = newStatus;

        return toResponse(appointment);
    }

    public AppointmentPageResponse filterAppointmentsPage(
            String patientName,
            Long healthcareUnitId,
            AppointmentStatus status,
            int page,
            int size) {

        if (page < 0 || size < 1 || size > 100) {
            throw new BadRequestException(
                "Page must be >= 0 and size must be between 1 and 100"
            );
        }

        var query = findVisibleAppointments(
            patientName,
            healthcareUnitId,
            status
        ).page(Page.of(page, size));

        long total = query.count();

        List<AppointmentResponse> appointments = query.list()
            .stream()
            .map(this::toResponse)
            .toList();

        int totalPages = (int) ((total + size - 1) / size);

        return new AppointmentPageResponse(
            appointments,
            page,
            size,
            total,
            totalPages
        );
    }

    public List<String> getBookedTimes(
            Long healthcareUnitId,
            LocalDate date) {

        if (healthcareUnitId == null || date == null) {
            throw new BadRequestException(
                "healthcareUnitId and date are required"
            );
        }

        if (HealthcareUnitEntity.findById(healthcareUnitId) == null) {
            throw new NotFoundException("Healthcare unit not found");
        }

        accessService.requireUnitAccess(healthcareUnitId);

        LocalDateTime startOfDay = date.atStartOfDay();
        LocalDateTime startOfNextDay = date.plusDays(1).atStartOfDay();

        List<AppointmentEntity> bookedAppointments =
            AppointmentEntity.<AppointmentEntity>list(
                "healthcareUnit.id = ?1 " +
                "AND appointmentTime >= ?2 " +
                "AND appointmentTime < ?3 " +
                "AND status = ?4 " +
                "ORDER BY appointmentTime",
                healthcareUnitId,
                startOfDay,
                startOfNextDay,
                AppointmentStatus.SCHEDULED
            );

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("HH:mm");

        return bookedAppointments.stream()
            .map(appointment -> appointment.appointmentTime.format(formatter))
            .distinct()
            .toList();
    }

    @Transactional
    public se.carebridge.fhir.FhirSearchPage<AppointmentResponse>
            searchFhirAppointments(
                Long id,
                Long patientId,
                AppointmentStatus status,
                LocalDateTime from,
                LocalDateTime to,
                int offset,
                int count) {

        if (offset < 0 || count < 1 || count > 100 ||
                offset > Integer.MAX_VALUE - count) {
            throw new BadRequestException(
                "Invalid FHIR pagination");
        }

        if (from != null && to != null &&
                !from.isBefore(to)) {
            throw new BadRequestException(
                "Invalid FHIR date range");
        }

        StringBuilder query = new StringBuilder(
            "appointmentEndTime IS NOT NULL " +
            "AND appointmentTimeZone IS NOT NULL");

        Map<String, Object> parameters = new HashMap<>();

        if (id != null) {
            query.append(" AND id = :id");
            parameters.put("id", id);
        }

        if (patientId != null) {
            query.append(" AND patient.id = :patientId");
            parameters.put("patientId", patientId);
        }

        if (status != null) {
            query.append(" AND status = :status");
            parameters.put("status", status);
        }

        if (from != null) {
            query.append(" AND appointmentTime >= :from");
            parameters.put("from", from);
        }

        if (to != null) {
            query.append(" AND appointmentTime < :to");
            parameters.put("to", to);
        }

        if (!accessService.isAdmin()) {
            List<Long> allowedIds =
                accessService.getAllowedUnitIds();

            if (allowedIds.isEmpty()) {
                return new se.carebridge.fhir.FhirSearchPage<>(
                    List.of(), 0, offset, count);
            }

            query.append(
                " AND healthcareUnit.id IN :allowedIds" +
                " AND patient.healthcareUnit.id IN :allowedIds");

            parameters.put("allowedIds", allowedIds);
        }

        var search = AppointmentEntity
            .<AppointmentEntity>find(
                query.toString(),
                Sort.by("appointmentTime").and("id"),
                parameters);

        long total = search.count();

        List<AppointmentResponse> appointments = search
            .range(offset, offset + count - 1)
            .list()
            .stream()
            .map(this::toResponse)
            .toList();

        return new se.carebridge.fhir.FhirSearchPage<>(
            appointments, total, offset, count);
    }
}

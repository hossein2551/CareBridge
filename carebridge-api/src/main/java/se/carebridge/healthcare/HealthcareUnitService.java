package se.carebridge.healthcare;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.NotFoundException;

import se.carebridge.healthcare.dto.HealthcareUnitRequest;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;

import java.util.List;
import java.util.Locale;

@ApplicationScoped
public class HealthcareUnitService {

    private HealthcareUnitResponse toResponse(HealthcareUnitEntity entity) {
        return new HealthcareUnitResponse(
            entity.id,
            entity.name,
            entity.city,
            entity.organizationCode,
            entity.createdAt
        );
    }

    public List<HealthcareUnitResponse> getAllUnits() {
        return HealthcareUnitEntity.<HealthcareUnitEntity>listAll()
            .stream()
            .map(this::toResponse)
            .toList();
    }

    public HealthcareUnitResponse getUnitById(Long id) {
        HealthcareUnitEntity entity = HealthcareUnitEntity.findById(id);

        if (entity == null) {
            throw new NotFoundException("Healthcare unit not found");
        }

        return toResponse(entity);
    }

    public List<HealthcareUnitResponse> searchByCity(String city) {
        String search = "%" + city.trim().toLowerCase(Locale.ROOT) + "%";

        return HealthcareUnitEntity.<HealthcareUnitEntity>list(
            "LOWER(city) LIKE ?1", search
        )
        .stream()
        .map(this::toResponse)
        .toList();
    }

    @Transactional
    public HealthcareUnitResponse createUnit(HealthcareUnitRequest request) {

        String code = request.organizationCode().trim();

        long existing = HealthcareUnitEntity.count(
            "organizationCode", code
        );

        if (existing > 0) {
            throw new WebApplicationException(
                "Organization code already exists", 409
            );
        }

        HealthcareUnitEntity entity = new HealthcareUnitEntity(
            request.name().trim(),
            request.city().trim(),
            code
        );

        entity.persistAndFlush();
        HealthcareUnitEntity.getEntityManager().refresh(entity);

        return toResponse(entity);
    }

    @jakarta.inject.Inject
    se.carebridge.security.HealthcareAccessService accessService;

    @Transactional
    public se.carebridge.fhir.FhirSearchPage<HealthcareUnitResponse>
            searchFhirOrganizations(
                Long id,
                String name,
                String identifier,
                String city,
                int offset,
                int count) {

        if (offset < 0 || count < 1 || count > 100 ||
                offset > Integer.MAX_VALUE - count) {
            throw new jakarta.ws.rs.BadRequestException(
                "Invalid FHIR pagination");
        }

        StringBuilder query = new StringBuilder("1 = 1");

        java.util.Map<String, Object> parameters =
            new java.util.HashMap<>();

        if (id != null) {
            query.append(" AND id = :id");
            parameters.put("id", id);
        }

        if (name != null && !name.isBlank()) {
            query.append(
                " AND LOWER(name) LIKE :name ESCAPE '!'");
            parameters.put("name", fhirStringPrefix(name));
        }

        if (identifier != null && !identifier.isBlank()) {
            query.append(
                " AND organizationCode = :identifier");
            parameters.put("identifier", identifier);
        }

        if (city != null && !city.isBlank()) {
            query.append(
                " AND LOWER(city) LIKE :city ESCAPE '!'");
            parameters.put("city", fhirStringPrefix(city));
        }

        if (!accessService.isAdmin()) {
            List<Long> allowedIds =
                accessService.getAllowedUnitIds();

            if (allowedIds.isEmpty()) {
                return new se.carebridge.fhir.FhirSearchPage<>(
                    List.of(), 0, offset, count);
            }

            query.append(" AND id IN :allowedIds");
            parameters.put("allowedIds", allowedIds);
        }

        var search = HealthcareUnitEntity
            .<HealthcareUnitEntity>find(
                query.toString(),
                io.quarkus.panache.common.Sort.by("id"),
                parameters);

        long total = search.count();

        List<HealthcareUnitResponse> organizations = search
            .range(offset, offset + count - 1)
            .list()
            .stream()
            .map(this::toResponse)
            .toList();

        return new se.carebridge.fhir.FhirSearchPage<>(
            organizations, total, offset, count);
    }

    private String fhirStringPrefix(String value) {
        return value.trim()
            .toLowerCase(Locale.ROOT)
            .replace("!", "!!")
            .replace("%", "!%")
            .replace("_", "!_") + "%";
    }
}
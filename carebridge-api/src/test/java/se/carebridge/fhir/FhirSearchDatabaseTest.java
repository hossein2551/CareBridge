package se.carebridge.fhir;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.security.TestSecurity;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import se.carebridge.patient.PatientService;
import se.carebridge.patient.dto.PatientRequest;
import se.carebridge.healthcare.HealthcareUnitService;
import se.carebridge.healthcare.dto.HealthcareUnitRequest;
import se.carebridge.appointment.AppointmentService;
import se.carebridge.appointment.AppointmentStatus;
import se.carebridge.appointment.dto.AppointmentRequest;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
@TestSecurity(user = "fhir-search-admin", roles = "ADMIN")
class FhirSearchDatabaseTest {

    @Inject
    PatientService patientService;

    @Inject
    HealthcareUnitService healthcareUnitService;

    @Inject
    AppointmentService appointmentService;

    @Inject
    EntityManager entityManager;

    private String unique() {
        return UUID.randomUUID().toString();
    }

    private Long createUnit(String name, String city) {
        return healthcareUnitService.createUnit(
            new HealthcareUnitRequest(
                name, city, unique())).id();
    }

    private Long createPatient(
            Long unitId,
            String given,
            String family,
            int year) {

        return patientService.createPatient(
            new PatientRequest(
                given, family, year, unitId)).id();
    }

    @Test
    @TestTransaction
    void searchesPatientByExactId() {
        Long unit = createUnit("FHIR Test Unit", "Kalmar");

        Long patient = createPatient(
            unit, "Synthetic", "Patient", 2000);

        entityManager.flush();

        var page = patientService.searchFhirPatients(
            patient, null, null, null,
            null, null, 0, 20);

        assertEquals(1, page.total());
        assertEquals(1, page.items().size());
        assertEquals(patient, page.items().getFirst().id());
    }

    @Test
    @TestTransaction
    void combinesPatientSearchFilters() {
        Long unit = createUnit("FHIR Filter Unit", "Kalmar");

        Long expected = createPatient(
            unit, "Alice", "Synthetic", 2000);

        createPatient(unit, "Bob", "Synthetic", 2000);
        createPatient(unit, "Alice", "Different", 2000);
        createPatient(unit, "Alice", "Synthetic", 2001);

        entityManager.flush();

        var page = patientService.searchFhirPatients(
            null, null, "syn", "ali",
            2000, unit, 0, 20);

        assertEquals(1, page.total());
        assertEquals(expected, page.items().getFirst().id());
    }

    @Test
    @TestTransaction
    void searchesPatientNameCaseInsensitively() {
        Long unit = createUnit("FHIR Name Unit", "Kalmar");

        Long expected = createPatient(
            unit, "Synthetic", "Andersson", 2000);

        createPatient(unit, "Different", "Person", 2000);

        entityManager.flush();

        var page = patientService.searchFhirPatients(
            null, "ANDER", null, null,
            null, unit, 0, 20);

        assertEquals(1, page.total());
        assertEquals(expected, page.items().getFirst().id());
    }

    @Test
    @TestTransaction
    void paginatesPatientsDeterministically() {
        Long unit = createUnit("FHIR Pagination Unit", "Kalmar");

        Long first = createPatient(
            unit, "First", "Synthetic", 2000);

        Long second = createPatient(
            unit, "Second", "Synthetic", 2000);

        Long third = createPatient(
            unit, "Third", "Synthetic", 2000);

        entityManager.flush();

        var pageOne = patientService.searchFhirPatients(
            null, null, null, null,
            null, unit, 0, 2);

        var pageTwo = patientService.searchFhirPatients(
            null, null, null, null,
            null, unit, 2, 2);

        assertEquals(3, pageOne.total());
        assertEquals(3, pageTwo.total());

        assertEquals(
            List.of(first, second),
            pageOne.items().stream()
                .map(item -> item.id()).toList());

        assertEquals(
            List.of(third),
            pageTwo.items().stream()
                .map(item -> item.id()).toList());

        assertTrue(pageOne.hasNext());
        assertFalse(pageTwo.hasNext());
        assertTrue(pageTwo.hasPrevious());
    }

    @Test
    @TestTransaction
    void searchesOrganizationByIdentifier() {
        String identifier = unique();

        var unit = healthcareUnitService.createUnit(
            new HealthcareUnitRequest(
                "FHIR Identifier Unit",
                "Kalmar",
                identifier));

        entityManager.flush();

        var page =
            healthcareUnitService.searchFhirOrganizations(
                null, null, identifier, null, 0, 20);

        assertEquals(1, page.total());
        assertEquals(unit.id(), page.items().getFirst().id());
    }

    @Test
    @TestTransaction
    void combinesOrganizationFilters() {
        Long unit = createUnit(
            "FHIR Organization Alpha", "Kalmar");

        entityManager.flush();

        var page =
            healthcareUnitService.searchFhirOrganizations(
                unit, "fhir organization",
                null, "kal", 0, 20);

        assertEquals(1, page.total());
        assertEquals(unit, page.items().getFirst().id());

        var noMatch =
            healthcareUnitService.searchFhirOrganizations(
                unit, null, null, "Stockholm", 0, 20);

        assertEquals(0, noMatch.total());
    }

    @Test
    @TestTransaction
    void combinesAppointmentSearchFilters() {
        Long unit = createUnit("FHIR Appointment Unit", "Kalmar");

        Long patient = createPatient(
            unit, "Synthetic", "Patient", 2000);

        LocalDateTime start = LocalDateTime.now()
            .plusDays(7)
            .withHour(10)
            .withMinute(0)
            .withSecond(0)
            .withNano(0);

        var appointment = appointmentService.createAppointment(
            new AppointmentRequest(
                patient, unit, start,
                start.plusMinutes(30),
                "Europe/Stockholm"));

        entityManager.flush();

        var page = appointmentService.searchFhirAppointments(
            null, patient, AppointmentStatus.SCHEDULED,
            start.toLocalDate().atStartOfDay(),
            start.toLocalDate().plusDays(1).atStartOfDay(),
            0, 20);

        assertEquals(1, page.total());
        assertEquals(
            appointment.id(),
            page.items().getFirst().id());

        var wrongStatus =
            appointmentService.searchFhirAppointments(
                null, patient, AppointmentStatus.CANCELLED,
                null, null, 0, 20);

        assertEquals(0, wrongStatus.total());

        var wrongDate =
            appointmentService.searchFhirAppointments(
                null, patient, null,
                start.plusDays(1),
                start.plusDays(2), 0, 20);

        assertEquals(0, wrongDate.total());
    }

    @Test
    @TestTransaction
    void excludesLegacyAppointmentsFromFhirSearch() {
        Long unit = createUnit("FHIR Legacy Unit", "Kalmar");

        Long patient = createPatient(
            unit, "Legacy", "Patient", 2000);

        LocalDateTime start = LocalDateTime.now()
            .plusDays(7)
            .withHour(11)
            .withMinute(0)
            .withSecond(0)
            .withNano(0);

        var appointment = appointmentService.createAppointment(
            new AppointmentRequest(patient, unit, start));

        entityManager.flush();

        var page = appointmentService.searchFhirAppointments(
            appointment.id(), null, null,
            null, null, 0, 20);

        assertEquals(0, page.total());
        assertTrue(page.items().isEmpty());
    }
}

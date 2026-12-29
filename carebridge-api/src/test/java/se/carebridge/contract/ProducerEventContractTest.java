package se.carebridge.contract;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.TestTransaction;
import io.quarkus.test.security.TestSecurity;

import jakarta.inject.Inject;
import jakarta.persistence.EntityManager;

import org.junit.jupiter.api.Test;

import se.carebridge.appointment.AppointmentService;
import se.carebridge.appointment.dto.AppointmentRequest;
import se.carebridge.healthcare.HealthcareUnitService;
import se.carebridge.healthcare.dto.HealthcareUnitRequest;
import se.carebridge.patient.PatientService;
import se.carebridge.patient.dto.PatientRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class ProducerEventContractTest {

    @Inject
    AppointmentService appointmentService;

    @Inject
    HealthcareUnitService healthcareUnitService;

    @Inject
    PatientService patientService;

    @Inject
    EntityManager entityManager;

    @Inject
    ObjectMapper mapper;

    @Test
    @TestTransaction
    @TestSecurity(user = "contract-admin", roles = "ADMIN")
    void shouldProduceAppointmentCreatedEventMatchingContract()
            throws Exception {

        String suffix = UUID.randomUUID().toString();

        var unit = healthcareUnitService.createUnit(
                new HealthcareUnitRequest(
                        "Contract Test Unit",
                        "Kalmar",
                        suffix
                )
        );

        var patient = patientService.createPatient(
                new PatientRequest(
                        "Contract",
                        "Patient",
                        2000,
                        unit.id()
                )
        );

        LocalDateTime start = LocalDateTime.now()
                .plusDays(7)
                .withHour(10)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);

        var appointment = appointmentService.createAppointment(
                new AppointmentRequest(
                        patient.id(),
                        unit.id(),
                        start
                )
        );

        entityManager.flush();

        var payloads = entityManager.createNativeQuery("""
                SELECT CAST(payload AS text)
                FROM outbox_events
                WHERE aggregate_type = 'Appointment'
                  AND aggregate_id = :appointmentId
                  AND event_type = 'AppointmentCreated'
                """)
                .setParameter("appointmentId", appointment.id())
                .getResultList();

        assertEquals(1, payloads.size());

        var event = mapper.readTree(payloads.getFirst().toString());

        assertFalse(event.has("patientId"));
        assertFalse(event.has("appointmentStartUtc"));
        assertFalse(event.has("appointmentEndUtc"));

        Path schemaPath = Path.of(
                "../contracts/events/appointment-created-v1.schema.json"
        ).toAbsolutePath().normalize();

        var schema = JsonSchemaFactory
                .getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(mapper.readTree(
                        Files.readString(schemaPath)
                ));

        var violations = schema.validate(event);

        assertTrue(
                violations.isEmpty(),
                () -> "Contract violations: " + violations
        );

        assertEquals(
                appointment.id().longValue(),
                event.get("appointmentId").asLong()
        );

        assertEquals(
                unit.id().longValue(),
                event.get("healthcareUnitId").asLong()
        );

        assertEquals(
                start,
                LocalDateTime.parse(
                        event.get("appointmentTime").asText()
                )
        );

        assertEquals(
                "SCHEDULED",
                event.get("status").asText()
        );
    }

    @Test
    @TestTransaction
    @TestSecurity(user = "contract-admin", roles = "ADMIN")
    void shouldProduceExtendedFhirAppointmentEventMatchingContract()
            throws Exception {

        String suffix = UUID.randomUUID().toString();

        var unit = healthcareUnitService.createUnit(
                new HealthcareUnitRequest(
                        "Contract Test Unit",
                        "Kalmar",
                        suffix
                )
        );

        var patient = patientService.createPatient(
                new PatientRequest(
                        "Contract",
                        "Patient",
                        2000,
                        unit.id()
                )
        );

        LocalDateTime start = LocalDateTime.now()
                .plusDays(7)
                .withHour(10)
                .withMinute(0)
                .withSecond(0)
                .withNano(0);

        var appointment = appointmentService.createAppointment(
                new AppointmentRequest(
                        patient.id(),
                        unit.id(),
                        start,
                        start.plusMinutes(30),
                        "Europe/Stockholm"
                )
        );

        entityManager.flush();

        var payloads = entityManager.createNativeQuery("""
                SELECT CAST(payload AS text)
                FROM outbox_events
                WHERE aggregate_type = 'Appointment'
                  AND aggregate_id = :appointmentId
                  AND event_type = 'AppointmentCreated'
                """)
                .setParameter("appointmentId", appointment.id())
                .getResultList();

        assertEquals(1, payloads.size());

        var event = mapper.readTree(payloads.getFirst().toString());

        Path schemaPath = Path.of(
                "../contracts/events/appointment-created-v1.schema.json"
        ).toAbsolutePath().normalize();

        var schema = JsonSchemaFactory
                .getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(mapper.readTree(
                        Files.readString(schemaPath)
                ));

        var violations = schema.validate(event);

        assertTrue(
                violations.isEmpty(),
                () -> "Contract violations: " + violations
        );

        assertEquals(
                appointment.id().longValue(),
                event.get("appointmentId").asLong()
        );

        assertEquals(
                unit.id().longValue(),
                event.get("healthcareUnitId").asLong()
        );

        assertEquals(
                start,
                LocalDateTime.parse(
                        event.get("appointmentTime").asText()
                )
        );

        assertEquals(
                "SCHEDULED",
                event.get("status").asText()
        );

        assertTrue(event.hasNonNull("patientId"));
        assertTrue(event.hasNonNull("appointmentStartUtc"));
        assertTrue(event.hasNonNull("appointmentEndUtc"));

        assertEquals(
                patient.id().longValue(),
                event.get("patientId").asLong()
        );

        var zone = java.time.ZoneId.of("Europe/Stockholm");

        assertEquals(
                start.atZone(zone).toInstant(),
                java.time.Instant.parse(
                        event.get("appointmentStartUtc").asText())
        );

        assertEquals(
                start.plusMinutes(30).atZone(zone).toInstant(),
                java.time.Instant.parse(
                        event.get("appointmentEndUtc").asText())
        );
    }
}

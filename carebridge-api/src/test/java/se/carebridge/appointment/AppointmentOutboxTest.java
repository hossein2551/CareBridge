package se.carebridge.appointment;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.hamcrest.Matchers.is;
import org.junit.jupiter.api.AfterEach;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.quarkus.narayana.jta.QuarkusTransaction;
import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import static io.restassured.RestAssured.given;
import jakarta.inject.Inject;
import se.carebridge.appointment.dto.AppointmentRequest;
import se.carebridge.healthcare.HealthcareUnitTestCleanup;
import se.carebridge.outbox.OutboxEventEntity;
import se.carebridge.outbox.OutboxStatus;
import se.carebridge.patient.PatientTestCleanup;

@QuarkusTest
@TestSecurity(user = "test-admin", roles = { "ADMIN" })
public class AppointmentOutboxTest {

  @Inject
  AppointmentTestCleanup appointmentCleanup;

  @Inject
  PatientTestCleanup patientCleanup;

  @Inject
  HealthcareUnitTestCleanup unitCleanup;

  @Inject
  ObjectMapper objectMapper;

  @Inject
  AppointmentService appointmentService;
  private final List<Long> appointmentIds = new ArrayList<>();
  private final List<Long> patientIds = new ArrayList<>();
  private final List<Long> unitIds = new ArrayList<>();

  private Long createUnit() {
    String unique = UUID.randomUUID().toString();

    Long id = given()
        .contentType("application/json")
        .body("""
            {
              "name": "Outbox Test Unit",
              "city": "Kalmar",
              "organizationCode": "OB-%s"
            }
            """.formatted(unique))
        .when()
        .post("/api/healthcare-units")
        .then()
        .statusCode(201)
        .extract().jsonPath().getLong("id");

    unitIds.add(id);
    return id;
  }

  private Long createPatient(Long unitId) {
    String unique = UUID.randomUUID()
        .toString().replace("-", "");

    Long id = given()
        .contentType("application/json")
        .body("""
            {
              "firstName": "Outbox%s",
              "lastName": "Test",
              "birthYear": 1995,
              "healthcareUnitId": %d
            }
            """.formatted(unique, unitId))
        .when()
        .post("/api/patients")
        .then()
        .statusCode(201)
        .extract().jsonPath().getLong("id");

    patientIds.add(id);
    return id;
  }

  private String futureTime() {
    return LocalDateTime.now()
        .plusDays(20)
        .withHour(10)
        .withMinute(0)
        .withSecond(0)
        .withNano(0)
        .toString();
  }

  private String requestBody(
      Long patientId,
      Long unitId,
      String appointmentTime) {

    return """
        {
          "patientId": %d,
          "healthcareUnitId": %d,
          "appointmentTime": "%s"
        }
        """.formatted(patientId, unitId, appointmentTime);
  }

  private Long bookAppointment(
      Long patientId,
      Long unitId,
      String appointmentTime) {

    Long id = given()
        .contentType("application/json")
        .body(requestBody(patientId, unitId, appointmentTime))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(201)
        .body("status", is("SCHEDULED"))
        .extract().jsonPath().getLong("id");

    appointmentIds.add(id);
    return id;
  }

  @AfterEach
  void cleanUp() {
    for (Long id : appointmentIds) {
      appointmentCleanup.deleteAppointment(id);
    }

    for (Long id : patientIds) {
      patientCleanup.deletePatient(id);
    }

    for (Long id : unitIds) {
      unitCleanup.deleteUnit(id);
    }

    appointmentIds.clear();
    patientIds.clear();
    unitIds.clear();
  }

  @Test
  void shouldCreateOutboxEventWhenAppointmentIsBooked()
      throws Exception {

    Long unitId = createUnit();
    Long patientId = createPatient(unitId);
    String time = futureTime();

    Long appointmentId =
        bookAppointment(patientId, unitId, time);

    List<OutboxEventEntity> events =
        OutboxEventEntity.list(
            "aggregateType = ?1 and aggregateId = ?2",
            "Appointment",
            appointmentId
        );

    assertEquals(1, events.size());

    OutboxEventEntity event = events.get(0);

    assertNotNull(event.id);
    assertEquals("Appointment", event.aggregateType);
    assertEquals(appointmentId, event.aggregateId);
    assertEquals("AppointmentCreated", event.eventType);
    assertEquals(OutboxStatus.PENDING, event.status);
    assertEquals(0, event.retryCount);
    assertNotNull(event.createdAt);
    assertNull(event.publishedAt);

    JsonNode payload = objectMapper.readTree(event.payload);

    assertEquals(
        appointmentId.longValue(),
        payload.get("appointmentId").asLong()
    );

    assertEquals(
        unitId.longValue(),
        payload.get("healthcareUnitId").asLong()
    );

    assertEquals(
        time,
        payload.get("appointmentTime").asText()
    );

    assertEquals(
        "SCHEDULED",
        payload.get("status").asText()
    );

    assertFalse(payload.has("patientId"));
    assertFalse(payload.has("firstName"));
    assertFalse(payload.has("lastName"));
  }
    @Test
  void shouldNotCreateOutboxEventForRejectedDoubleBooking() {

    Long unitId = createUnit();
    Long firstPatient = createPatient(unitId);
    Long secondPatient = createPatient(unitId);

    String time = futureTime();

    Long appointmentId =
        bookAppointment(firstPatient, unitId, time);

    long eventsBefore = OutboxEventEntity.count(
        "aggregateType = ?1",
        "Appointment"
    );

    given()
        .contentType("application/json")
        .body(requestBody(secondPatient, unitId, time))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(409);

    long eventsAfter = OutboxEventEntity.count(
        "aggregateType = ?1",
        "Appointment"
    );

    assertEquals(eventsBefore, eventsAfter);

    assertEquals(
        1L,
        OutboxEventEntity.count(
            "aggregateType = ?1 and aggregateId = ?2",
            "Appointment",
            appointmentId
        )
    );
  }
    @Test
  void shouldRollbackAppointmentAndOutboxEventTogether() {

    Long unitId = createUnit();
    Long patientId = createPatient(unitId);
    LocalDateTime time = LocalDateTime.parse(futureTime());

    long appointmentsBefore = AppointmentEntity.count(
        "healthcareUnit.id", unitId
    );

    long eventsBefore = OutboxEventEntity.count(
        "aggregateType", "Appointment"
    );

    IllegalStateException error = assertThrows(
        IllegalStateException.class,
        () -> QuarkusTransaction.requiringNew().run(() -> {

          AppointmentRequest request =
              new AppointmentRequest(patientId, unitId, time);

          appointmentService.createAppointment(request);

          AppointmentEntity.flush();
          OutboxEventEntity.flush();

          assertEquals(
              appointmentsBefore + 1,
              AppointmentEntity.count(
                  "healthcareUnit.id", unitId
              )
          );

          assertEquals(
              eventsBefore + 1,
              OutboxEventEntity.count(
                  "aggregateType", "Appointment"
              )
          );

          throw new IllegalStateException("Simulated rollback");
        })
    );

    assertEquals("Simulated rollback", error.getMessage());

    assertEquals(
        appointmentsBefore,
        AppointmentEntity.count(
            "healthcareUnit.id", unitId
        )
    );

    assertEquals(
        eventsBefore,
        OutboxEventEntity.count(
            "aggregateType", "Appointment"
        )
    );
  }
    @Test
  void shouldDeleteOutboxEventWhenTestAppointmentIsCleanedUp() {

    Long unitId = createUnit();
    Long patientId = createPatient(unitId);

    Long appointmentId =
        bookAppointment(patientId, unitId, futureTime());

    assertEquals(
        1L,
        OutboxEventEntity.count(
            "aggregateType = ?1 and aggregateId = ?2",
            "Appointment",
            appointmentId
        )
    );

    appointmentCleanup.deleteAppointment(appointmentId);

    assertNull(AppointmentEntity.findById(appointmentId));

    assertEquals(
        0L,
        OutboxEventEntity.count(
            "aggregateType = ?1 and aggregateId = ?2",
            "Appointment",
            appointmentId
        )
    );

    appointmentIds.remove(appointmentId);
  }
}
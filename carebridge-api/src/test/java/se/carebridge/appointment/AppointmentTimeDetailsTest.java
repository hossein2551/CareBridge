
package se.carebridge.appointment;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import jakarta.inject.Inject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import se.carebridge.patient.PatientTestCleanup;
import se.carebridge.healthcare.HealthcareUnitTestCleanup;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static io.restassured.RestAssured.given;
import static org.hamcrest.Matchers.is;

@QuarkusTest
@TestSecurity(user = "test-admin", roles = { "ADMIN" })
public class AppointmentTimeDetailsTest {

  @Inject
  AppointmentTestCleanup appointmentCleanup;

  @Inject
  PatientTestCleanup patientCleanup;

  @Inject
  HealthcareUnitTestCleanup unitCleanup;

  private final List<Long> appointmentIds = new ArrayList<>();
  private final List<Long> patientIds = new ArrayList<>();
  private final List<Long> unitIds = new ArrayList<>();

  private Long createUnit() {
    String unique = UUID.randomUUID().toString();

    Long id = given()
        .contentType("application/json")
        .body("""
            {
              "name": "Double Booking Test Unit",
              "city": "Kalmar",
              "organizationCode": "DB-%s"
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
              "firstName": "Booking%s",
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

  private java.util.Map<String, Object> timedRequest(
      Long patientId, Long unitId,
      LocalDateTime start, LocalDateTime end, String zone) {

    var body = new java.util.HashMap<String, Object>();

    body.put("patientId", patientId);
    body.put("healthcareUnitId", unitId);
    body.put("appointmentTime", start.toString());
    body.put("appointmentEndTime", end.toString());

    if (zone != null) {
      body.put("appointmentTimeZone", zone);
    }

    return body;
  }

  private Long bookTimed(
      Long patientId, Long unitId,
      LocalDateTime start, LocalDateTime end, String zone) {

    Long id = given()
        .contentType("application/json")
        .body(timedRequest(patientId, unitId, start, end, zone))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(201)
        .extract().jsonPath().getLong("id");

    appointmentIds.add(id);
    return id;
  }

  @Test
  void shouldPersistTimeDetailsAndExportFhir() {
    Long unit = createUnit();
    Long patient = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());
    var end = start.plusMinutes(30);

    Long id = bookTimed(
        patient, unit, start, end, "Europe/Stockholm"
    );

    given()
        .when()
        .get("/api/appointments/{id}", id)
        .then()
        .statusCode(200)
        .body("appointmentTimeZone", is("Europe/Stockholm"))
        .body("appointmentEndTime",
            is(end.format(
                java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME
            )));

    var zone = java.time.ZoneId.of("Europe/Stockholm");

    given()
        .accept("application/fhir+json")
        .when()
        .get("/fhir/Appointment/{id}", id)
        .then()
        .statusCode(200)
        .contentType("application/fhir+json")
        .body("resourceType", is("Appointment"))
        .body("status", is("booked"))
        .body("start", is(start.atZone(zone).toInstant().toString()))
        .body("end", is(end.atZone(zone).toInstant().toString()))
        .body("participant[0].actor.reference",
            is("Patient/" + patient));
  }

  @Test
  void shouldUseDefaultTimeZone() {
    Long unit = createUnit();
    Long patient = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    Long id = bookTimed(
        patient, unit, start, start.plusMinutes(30), null
    );

    given()
        .when()
        .get("/api/appointments/{id}", id)
        .then()
        .statusCode(200)
        .body("appointmentTimeZone", is("Europe/Stockholm"));
  }

  @Test
  void shouldRejectEndBeforeStart() {
    Long unit = createUnit();
    Long patient = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    given()
        .contentType("application/json")
        .body(timedRequest(patient, unit, start,
            start.minusMinutes(30), "Europe/Stockholm"))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(400);
  }

  @Test
  void shouldRejectInvalidTimeZone() {
    Long unit = createUnit();
    Long patient = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    given()
        .contentType("application/json")
        .body(timedRequest(patient, unit, start,
            start.plusMinutes(30), "Invalid/Zone"))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(400);
  }

  @Test
  void shouldRejectNonexistentLocalTime() {
    Long unit = createUnit();
    Long patient = createPatient(unit);

    int year = java.time.Year.now().getValue() + 1;

    var day = java.time.LocalDate.of(year, 3, 31)
        .with(java.time.temporal.TemporalAdjusters
            .previousOrSame(java.time.DayOfWeek.SUNDAY));

    var start = day.atTime(2, 15);

    given()
        .contentType("application/json")
        .body(timedRequest(patient, unit, start,
            day.atTime(3, 30), "Europe/Stockholm"))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(400);
  }

  @Test
  void shouldRejectAmbiguousLocalTime() {
    Long unit = createUnit();
    Long patient = createPatient(unit);

    int year = java.time.Year.now().getValue() + 1;

    var day = java.time.LocalDate.of(year, 10, 31)
        .with(java.time.temporal.TemporalAdjusters
            .previousOrSame(java.time.DayOfWeek.SUNDAY));

    var start = day.atTime(2, 15);

    given()
        .contentType("application/json")
        .body(timedRequest(patient, unit, start,
            day.atTime(3, 30), "Europe/Stockholm"))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(400);
  }

  @Test
  void shouldRejectLegacyAppointmentFhirExport() {
    Long unit = createUnit();
    Long patient = createPatient(unit);

    Long id = bookAppointment(patient, unit, futureTime());

    given()
        .accept("application/fhir+json")
        .when()
        .get("/fhir/Appointment/{id}", id)
        .then()
        .statusCode(422);
  }


  private void expectBookingConflict(
      Long patient, Long unit,
      LocalDateTime start, LocalDateTime end) {

    given()
        .contentType("application/json")
        .body(timedRequest(patient, unit, start,
            end, "Europe/Stockholm"))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(409);
  }

  @Test
  void shouldRejectPartialOverlap() {
    Long unit = createUnit();
    Long first = createPatient(unit);
    Long second = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    bookTimed(first, unit, start,
        start.plusMinutes(30), "Europe/Stockholm");

    expectBookingConflict(second, unit,
        start.plusMinutes(15), start.plusMinutes(45));
  }

  @Test
  void shouldRejectContainedAppointment() {
    Long unit = createUnit();
    Long first = createPatient(unit);
    Long second = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    bookTimed(first, unit, start,
        start.plusHours(1), "Europe/Stockholm");

    expectBookingConflict(second, unit,
        start.plusMinutes(15), start.plusMinutes(30));
  }

  @Test
  void shouldAllowAdjacentAppointments() {
    Long unit = createUnit();
    Long first = createPatient(unit);
    Long second = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    bookTimed(first, unit, start,
        start.plusMinutes(30), "Europe/Stockholm");

    bookTimed(second, unit, start.plusMinutes(30),
        start.plusHours(1), "Europe/Stockholm");
  }

  @Test
  void shouldAllowOverlappingAppointmentsAtDifferentUnits() {
    Long firstUnit = createUnit();
    Long secondUnit = createUnit();

    Long first = createPatient(firstUnit);
    Long second = createPatient(secondUnit);

    var start = LocalDateTime.parse(futureTime());

    bookTimed(first, firstUnit, start,
        start.plusMinutes(30), "Europe/Stockholm");

    bookTimed(second, secondUnit, start,
        start.plusMinutes(30), "Europe/Stockholm");
  }

  @Test
  void shouldAllowOverlapAfterCancellation() {
    Long unit = createUnit();
    Long first = createPatient(unit);
    Long second = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    Long id = bookTimed(first, unit, start,
        start.plusMinutes(30), "Europe/Stockholm");

    given()
        .contentType("application/json")
        .body("\"CANCELLED\"")
        .when()
        .patch("/api/appointments/{id}/status", id)
        .then()
        .statusCode(200);

    bookTimed(second, unit, start.plusMinutes(15),
        start.plusMinutes(45), "Europe/Stockholm");
  }

  @Test
  void shouldProtectLegacyAppointmentStartTime() {
    Long unit = createUnit();
    Long first = createPatient(unit);
    Long second = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    bookAppointment(first, unit, start.toString());

    expectBookingConflict(second, unit,
        start.minusMinutes(15), start.plusMinutes(15));
  }



  @Test
  void shouldRejectDifferentTimeZone() {
    Long unit = createUnit();
    Long patient = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    given()
        .contentType("application/json")
        .body(timedRequest(patient, unit, start,
            start.plusMinutes(30), "America/New_York"))
        .when()
        .post("/api/appointments")
        .then()
        .statusCode(400);
  }



  @Test
  void shouldPreventConcurrentOverlappingBookings() throws Exception {
    Long unit = createUnit();
    Long first = createPatient(unit);
    Long second = createPatient(unit);

    var start = LocalDateTime.parse(futureTime());

    var executor = java.util.concurrent.Executors
        .newFixedThreadPool(2);

    var ready = new java.util.concurrent.CountDownLatch(2);
    var release = new java.util.concurrent.CountDownLatch(1);

    try {
      java.util.concurrent.Callable<io.restassured.response.Response>
          firstRequest = () -> {
            ready.countDown();
            release.await();

            return given()
                .contentType("application/json")
                .body(timedRequest(first, unit, start,
                    start.plusMinutes(30), "Europe/Stockholm"))
                .post("/api/appointments");
          };

      java.util.concurrent.Callable<io.restassured.response.Response>
          secondRequest = () -> {
            ready.countDown();
            release.await();

            return given()
                .contentType("application/json")
                .body(timedRequest(second, unit,
                    start.plusMinutes(15),
                    start.plusMinutes(45), "Europe/Stockholm"))
                .post("/api/appointments");
          };

      var firstFuture = executor.submit(firstRequest);
      var secondFuture = executor.submit(secondRequest);

      org.junit.jupiter.api.Assertions.assertTrue(
          ready.await(10, java.util.concurrent.TimeUnit.SECONDS));

      release.countDown();

      var firstResponse = firstFuture.get(
          30, java.util.concurrent.TimeUnit.SECONDS);

      var secondResponse = secondFuture.get(
          30, java.util.concurrent.TimeUnit.SECONDS);

      for (var response : List.of(firstResponse, secondResponse)) {
        if (response.statusCode() == 201) {
          appointmentIds.add(response.jsonPath().getLong("id"));
        }
      }

      var statuses = new ArrayList<Integer>();

      statuses.add(firstResponse.statusCode());
      statuses.add(secondResponse.statusCode());
      statuses.sort(Integer::compareTo);

      org.junit.jupiter.api.Assertions.assertEquals(
          List.of(201, 409), statuses);

      org.junit.jupiter.api.Assertions.assertEquals(
          1, appointmentIds.size());

      System.out.println(
          "CONCURRENT BOOKING RESULT: " + statuses);

    } finally {
      release.countDown();
      executor.shutdownNow();
    }
  }

}

package se.carebridge.fhir;

import ca.uhn.fhir.context.FhirContext;

import io.quarkus.test.junit.QuarkusTest;
import io.quarkus.test.security.TestSecurity;
import io.quarkus.test.InjectMock;

import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.CapabilityStatement;
import org.hl7.fhir.r4.model.Enumerations;
import org.junit.jupiter.api.Test;

import se.carebridge.appointment.AppointmentService;
import se.carebridge.appointment.AppointmentStatus;
import se.carebridge.appointment.dto.AppointmentResponse;

import java.time.LocalDateTime;

import static io.restassured.RestAssured.given;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@QuarkusTest
class FhirTypedResourceTest {

    private static final FhirContext CONTEXT =
        FhirContext.forR4Cached();

    @InjectMock
    AppointmentService appointmentService;

    @Test
    void returnsPublicCapabilityStatement() {
        var json = given()
            .accept("application/fhir+json")
        .when()
            .get("/fhir/metadata")
        .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .extract().asString();

        var resource = CONTEXT.newJsonParser()
            .parseResource(CapabilityStatement.class, json);

        assertEquals(
            Enumerations.FHIRVersion._4_0_1,
            resource.getFhirVersion());

        assertEquals("CareBridge",
            resource.getSoftware().getName());

        var resources = resource.getRestFirstRep()
            .getResource();

        assertEquals(3, resources.size());

        for (var type : java.util.List.of(
                "Patient", "Organization", "Appointment")) {

            assertTrue(resources.stream().anyMatch(r ->
                type.equals(r.getType()) &&
                r.getInteraction().stream().anyMatch(i ->
                    i.getCode() ==
                    CapabilityStatement.TypeRestfulInteraction.READ)));
        }
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void returnsTypedAppointment() {
        var start = LocalDateTime.of(
            2027, 1, 15, 10, 0);

        when(appointmentService.getAppointmentById(1L))
            .thenReturn(new AppointmentResponse(
                1L, 2L, 3L, start,
                AppointmentStatus.SCHEDULED,
                start.plusMinutes(30),
                "Europe/Stockholm"));

        var json = given()
            .accept("application/fhir+json")
        .when()
            .get("/fhir/Appointment/1")
        .then()
            .statusCode(200)
            .contentType("application/fhir+json")
            .extract().asString();

        var resource = CONTEXT.newJsonParser()
            .parseResource(Appointment.class, json);

        assertEquals("1",
            resource.getIdElement().getIdPart());

        assertEquals(
            Appointment.AppointmentStatus.BOOKED,
            resource.getStatus());

        assertEquals(
            "2027-01-15T09:00:00Z",
            resource.getStart().toInstant().toString());

        assertEquals(
            "2027-01-15T09:30:00Z",
            resource.getEnd().toInstant().toString());

        assertEquals("Patient/2",
            resource.getParticipantFirstRep()
                .getActor().getReference());

        assertEquals("Organization/3",
            resource.getSupportingInformation()
                .get(0).getReference());
    }

    @Test
    void rejectsAnonymousAppointmentAccess() {
        given()
        .when()
            .get("/fhir/Appointment/1")
        .then()
            .statusCode(401);
    }

    @Test
    @TestSecurity(user = "doctor", roles = "DOCTOR")
    void rejectsUnauthorizedAppointmentAccess() {
        when(appointmentService.getAppointmentById(1L))
            .thenThrow(new jakarta.ws.rs.ForbiddenException());

        given()
        .when()
            .get("/fhir/Appointment/1")
        .then()
            .statusCode(403);
    }

    @Test
    @TestSecurity(user = "admin", roles = "ADMIN")
    void rejectsLegacyAppointment() {
        when(appointmentService.getAppointmentById(1L))
            .thenReturn(new AppointmentResponse(
                1L, 2L, 3L,
                LocalDateTime.of(2027, 1, 15, 10, 0),
                AppointmentStatus.SCHEDULED));

        given()
        .when()
            .get("/fhir/Appointment/1")
        .then()
            .statusCode(422);
    }
}

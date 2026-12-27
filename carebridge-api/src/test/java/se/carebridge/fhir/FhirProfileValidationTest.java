package se.carebridge.fhir;

import org.hl7.fhir.r4.model.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class FhirProfileValidationTest {

    private final FhirValidationService validator =
        new FhirValidationService();

    private static final String BASE =
        "https://carebridge.example/fhir/StructureDefinition/";

    private Patient patient() {
        var resource = new Patient();
        resource.setId("1");
        resource.getMeta().addProfile(BASE + "carebridge-patient");
        resource.addName().setFamily("Synthetic").addGiven("Test");
        resource.setBirthDateElement(new DateType("1990"));
        return resource;
    }

    private Organization organization() {
        var resource = new Organization();
        resource.setId("1");
        resource.getMeta().addProfile(BASE + "carebridge-organization");
        resource.setName("Synthetic Healthcare Unit");
        resource.addIdentifier().setValue("TEST-001");
        resource.addAddress().setCity("Kalmar");
        return resource;
    }

    private Appointment appointment() {
        var resource = new Appointment();
        resource.setId("1");
        resource.getMeta().addProfile(BASE + "carebridge-appointment");
        resource.setStatus(Appointment.AppointmentStatus.BOOKED);
        resource.setStartElement(
            new InstantType("2027-01-15T09:00:00Z"));
        resource.setEndElement(
            new InstantType("2027-01-15T09:30:00Z"));
        resource.addParticipant()
            .setActor(new Reference("Patient/1"))
            .setStatus(Appointment.ParticipationStatus.NEEDSACTION);
        resource.addSupportingInformation(
            new Reference("Organization/1"));
        return resource;
    }

    private void assertValid(Resource resource) {
        var result = validator.validate(resource);
        assertTrue(result.isSuccessful(),
            () -> result.getMessages().toString());
    }

    private void assertInvalid(Resource resource, String location) {
        var result = validator.validate(resource);
        assertFalse(result.isSuccessful());

        assertTrue(result.getMessages().stream()
            .anyMatch(message ->
                message.getLocationString() != null &&
                message.getLocationString().contains(location) &&
                (message.getSeverity().name().equals("ERROR") ||
                 message.getSeverity().name().equals("FATAL"))),
            () -> result.getMessages().toString());
    }

    @Test
    void acceptsValidPatient() {
        assertValid(patient());
    }

    @Test
    void acceptsValidOrganization() {
        assertValid(organization());
    }

    @Test
    void acceptsValidAppointment() {
        assertValid(appointment());
    }

    @Test
    void rejectsPatientWithoutBirthYear() {
        var resource = patient();
        resource.setBirthDateElement(null);
        assertInvalid(resource, "Patient");
    }

    @Test
    void rejectsPatientWithoutName() {
        var resource = patient();
        resource.getName().clear();
        assertInvalid(resource, "Patient");
    }

    @Test
    void rejectsOrganizationWithoutIdentifier() {
        var resource = organization();
        resource.getIdentifier().clear();
        assertInvalid(resource, "Organization");
    }

    @Test
    void rejectsOrganizationWithoutAddress() {
        var resource = organization();
        resource.getAddress().clear();
        assertInvalid(resource, "Organization");
    }

    @Test
    void rejectsAppointmentWithoutSupportingInformation() {
        var resource = appointment();
        resource.getSupportingInformation().clear();
        assertInvalid(resource, "Appointment");
    }
}
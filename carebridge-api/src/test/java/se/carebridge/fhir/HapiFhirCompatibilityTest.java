package se.carebridge.fhir;

import ca.uhn.fhir.context.FhirContext;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Organization;
import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.DateType;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class HapiFhirCompatibilityTest {

    private static final FhirContext context =
        FhirContext.forR4Cached();

    @Test
    void serializesAndParsesPatient() {
        var patient = new Patient();
        patient.setId("1");
        patient.addName()
            .setFamily("Patient")
            .addGiven("Synthetic");

        patient.setBirthDateElement(new DateType("2000"));

        var parser = context.newJsonParser();
        var json = parser.encodeResourceToString(patient);
        var result = parser.parseResource(Patient.class, json);

        assertEquals("1", result.getIdElement().getIdPart());
        assertEquals("2000",
            result.getBirthDateElement().getValueAsString());
        assertEquals("Patient",
            result.getNameFirstRep().getFamily());
        assertEquals("Synthetic",
            result.getNameFirstRep().getGivenAsSingleString());
    }

    @Test
    void serializesAndParsesOrganization() {
        var organization = new Organization();
        organization.setId("5");
        organization.setName("CareBridge Kalmar");
        organization.addIdentifier().setValue("CB-005");
        organization.addAddress().setCity("Kalmar");

        var parser = context.newJsonParser();
        var json = parser.encodeResourceToString(organization);
        var result = parser.parseResource(Organization.class, json);

        assertEquals("5", result.getIdElement().getIdPart());
        assertEquals("CareBridge Kalmar", result.getName());
        assertEquals("CB-005",
            result.getIdentifierFirstRep().getValue());
        assertEquals("Kalmar",
            result.getAddressFirstRep().getCity());
    }

    @Test
    void serializesAndParsesAppointment() {
        var appointment = new Appointment();
        appointment.setId("10");
        appointment.setStatus(
            Appointment.AppointmentStatus.BOOKED);

        var parser = context.newJsonParser();
        var json = parser.encodeResourceToString(appointment);
        var result = parser.parseResource(Appointment.class, json);

        assertEquals("10", result.getIdElement().getIdPart());
        assertEquals(
            Appointment.AppointmentStatus.BOOKED,
            result.getStatus());
    }
}

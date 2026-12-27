package se.carebridge.fhir;

import ca.uhn.fhir.context.FhirContext;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.ws.rs.WebApplicationException;

import org.hl7.fhir.r4.model.Appointment;
import org.hl7.fhir.r4.model.DateType;
import org.hl7.fhir.r4.model.InstantType;
import org.hl7.fhir.r4.model.Organization;
import org.hl7.fhir.r4.model.Patient;
import org.hl7.fhir.r4.model.Reference;
import org.hl7.fhir.r4.model.Resource;

import se.carebridge.patient.dto.PatientResponse;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;
import se.carebridge.appointment.dto.AppointmentResponse;

import java.time.ZoneId;

@ApplicationScoped
public class FhirMapper {

    private static final FhirContext CONTEXT =
        FhirContext.forR4Cached();

    public Patient toPatientResource(PatientResponse patient) {
        var resource = new Patient();
        resource.getMeta().addProfile("https://carebridge.example/fhir/StructureDefinition/carebridge-patient");

        resource.setId(patient.id().toString());

        resource.addName()
            .setFamily(patient.lastName())
            .addGiven(patient.firstName());

        resource.setBirthDateElement(
            new DateType(patient.birthYear().toString()));

        if (patient.healthcareUnitId() != null) {
            resource.setManagingOrganization(
                new Reference(
                    "Organization/" + patient.healthcareUnitId()));
        }

        return resource;
    }

    public Organization toOrganizationResource(
            HealthcareUnitResponse unit) {

        var resource = new Organization();
        resource.getMeta().addProfile("https://carebridge.example/fhir/StructureDefinition/carebridge-organization");

        resource.setId(unit.id().toString());
        resource.setName(unit.name());

        resource.addIdentifier()
            .setValue(unit.organizationCode());

        resource.addAddress()
            .setCity(unit.city());

        return resource;
    }

    public Appointment toAppointmentResource(
            AppointmentResponse appointment) {

        if (appointment.appointmentEndTime() == null ||
                appointment.appointmentTimeZone() == null) {
            throw new WebApplicationException(
                "Appointment has incomplete time information", 422);
        }

        var zone = ZoneId.of(
            appointment.appointmentTimeZone());

        var resource = new Appointment();
        resource.getMeta().addProfile("https://carebridge.example/fhir/StructureDefinition/carebridge-appointment");

        resource.setId(appointment.id().toString());

        resource.setStatus(switch (appointment.status()) {
            case SCHEDULED ->
                Appointment.AppointmentStatus.BOOKED;
            case COMPLETED ->
                Appointment.AppointmentStatus.FULFILLED;
            case CANCELLED ->
                Appointment.AppointmentStatus.CANCELLED;
        });

        resource.setStartElement(new InstantType(
            appointment.appointmentTime()
                .atZone(zone).toInstant().toString()));

        resource.setEndElement(new InstantType(
            appointment.appointmentEndTime()
                .atZone(zone).toInstant().toString()));

        resource.addParticipant()
            .setActor(new Reference(
                "Patient/" + appointment.patientId()))
            .setStatus(
                Appointment.ParticipationStatus.NEEDSACTION);

        resource.addSupportingInformation(
            new Reference(
                "Organization/" + appointment.healthcareUnitId()));

        return resource;
    }

    public String toJson(Resource resource) {
        return CONTEXT.newJsonParser()
            .encodeResourceToString(resource);
    }
}

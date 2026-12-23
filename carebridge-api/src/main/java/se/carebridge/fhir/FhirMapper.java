package se.carebridge.fhir;

import jakarta.enterprise.context.ApplicationScoped;
import se.carebridge.patient.dto.PatientResponse;
import se.carebridge.healthcare.dto.HealthcareUnitResponse;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@ApplicationScoped
public class FhirMapper {

    public Map<String, Object> toPatient(PatientResponse patient) {
        Map<String, Object> resource = new LinkedHashMap<>();

        resource.put("resourceType", "Patient");
        resource.put("id", patient.id().toString());

        resource.put("name", List.of(Map.of(
            "family", patient.lastName(),
            "given", List.of(patient.firstName())
        )));

        resource.put("birthDate", patient.birthYear().toString());

        if (patient.healthcareUnitId() != null) {
            resource.put("managingOrganization", Map.of(
                "reference", "Organization/" + patient.healthcareUnitId()
            ));
        }

        return resource;
    }

    public Map<String, Object> toOrganization(
            HealthcareUnitResponse unit) {

        Map<String, Object> resource = new LinkedHashMap<>();

        resource.put("resourceType", "Organization");
        resource.put("id", unit.id().toString());
        resource.put("name", unit.name());

        resource.put("identifier", List.of(Map.of(
            "value", unit.organizationCode()
        )));

        resource.put("address", List.of(Map.of(
            "city", unit.city()
        )));

        return resource;
    }

    public Map<String, Object> toAppointment(
            se.carebridge.appointment.dto.AppointmentResponse appointment) {

        if (appointment.appointmentEndTime() == null ||
                appointment.appointmentTimeZone() == null) {
            throw new jakarta.ws.rs.WebApplicationException(
                "Appointment has incomplete time information", 422
            );
        }

        var zone = java.time.ZoneId.of(
            appointment.appointmentTimeZone()
        );

        String status = switch (appointment.status()) {
            case SCHEDULED -> "booked";
            case COMPLETED -> "fulfilled";
            case CANCELLED -> "cancelled";
        };

        Map<String, Object> resource = new LinkedHashMap<>();

        resource.put("resourceType", "Appointment");
        resource.put("id", appointment.id().toString());
        resource.put("status", status);

        resource.put("start",
            appointment.appointmentTime()
                .atZone(zone).toInstant().toString());

        resource.put("end",
            appointment.appointmentEndTime()
                .atZone(zone).toInstant().toString());

        resource.put("participant", List.of(
            Map.of(
                "actor", Map.of(
                    "reference", "Patient/" + appointment.patientId()
                ),
                "status", "needs-action"
            )
        ));

        resource.put("supportingInformation", List.of(
            Map.of(
                "reference",
                "Organization/" + appointment.healthcareUnitId()
            )
        ));

        return resource;
    }
}

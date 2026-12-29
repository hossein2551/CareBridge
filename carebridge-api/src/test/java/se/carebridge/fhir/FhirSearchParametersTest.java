package se.carebridge.fhir;

import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.core.MultivaluedHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.CsvSource;

import se.carebridge.appointment.AppointmentStatus;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FhirSearchParametersTest {

    @Test
    void acceptsValidId() {
        assertEquals(42L, FhirSearchParameters.id("42"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "0", "-1", "abc", "1.5", "",
        "9223372036854775808"
    })
    void rejectsInvalidIds(String value) {
        assertThrows(BadRequestException.class,
            () -> FhirSearchParameters.id(value));
    }

    @Test
    void acceptsRelativePatientReference() {
        assertEquals(42L,
            FhirSearchParameters.reference(
                "Patient/42", "Patient"));
    }

    @Test
    void rejectsWrongReferenceType() {
        assertThrows(BadRequestException.class,
            () -> FhirSearchParameters.reference(
                "Organization/42", "Patient"));
    }

    @Test
    void acceptsBirthYear() {
        assertEquals(2000,
            FhirSearchParameters.birthYear("2000"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "0000", "2000-01-01", "abc", "20"
    })
    void rejectsUnsupportedBirthDates(String value) {
        assertThrows(BadRequestException.class,
            () -> FhirSearchParameters.birthYear(value));
    }

    @Test
    void acceptsLeapDay() {
        assertEquals(
            LocalDate.of(2028, 2, 29),
            FhirSearchParameters.date("2028-02-29"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "2027-02-29", "2027-13-01",
        "2027-01-32", "2027", "0000-01-01"
    })
    void rejectsInvalidDates(String value) {
        assertThrows(BadRequestException.class,
            () -> FhirSearchParameters.date(value));
    }

    @Test
    void createsHalfOpenDateRange() {
        assertEquals(
            LocalDateTime.of(2027, 1, 15, 0, 0),
            FhirSearchParameters.dateFrom("2027-01-15"));

        assertEquals(
            LocalDateTime.of(2027, 1, 16, 0, 0),
            FhirSearchParameters.dateTo("2027-01-15"));
    }

    @Test
    void appliesPaginationDefaults() {
        assertEquals(20, FhirSearchParameters.count(null));
        assertEquals(0, FhirSearchParameters.offset(null));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "101", "abc"})
    void rejectsInvalidCount(String value) {
        assertThrows(BadRequestException.class,
            () -> FhirSearchParameters.count(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "1000001", "abc"})
    void rejectsInvalidOffset(String value) {
        assertThrows(BadRequestException.class,
            () -> FhirSearchParameters.offset(value));
    }

    @ParameterizedTest
    @CsvSource({
        "booked,SCHEDULED",
        "fulfilled,COMPLETED",
        "cancelled,CANCELLED"
    })
    void mapsAppointmentStatus(
            String value, AppointmentStatus expected) {

        assertEquals(expected,
            FhirSearchParameters.appointmentStatus(value));
    }

    @Test
    void rejectsUnsupportedStatus() {
        assertThrows(BadRequestException.class,
            () -> FhirSearchParameters.appointmentStatus(
                "proposed"));
    }

    @Test
    void acceptsSupportedParameters() {
        var parameters =
            new MultivaluedHashMap<String, String>();

        parameters.add("name", "Synthetic");
        parameters.add("_count", "20");

        assertDoesNotThrow(() ->
            FhirSearchParameters.validate(
                parameters, Set.of("name", "_count")));
    }

    @Test
    void rejectsUnknownParameter() {
        var parameters =
            new MultivaluedHashMap<String, String>();

        parameters.add("unknown", "value");

        assertThrows(BadRequestException.class, () ->
            FhirSearchParameters.validate(
                parameters, Set.of("name")));
    }

    @Test
    void rejectsRepeatedParameter() {
        var parameters =
            new MultivaluedHashMap<String, String>();

        parameters.add("name", "First");
        parameters.add("name", "Second");

        assertThrows(BadRequestException.class, () ->
            FhirSearchParameters.validate(
                parameters, Set.of("name")));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "First,Second", "A\\B"})
    void rejectsUnsupportedParameterValues(String value) {
        var parameters =
            new MultivaluedHashMap<String, String>();

        parameters.add("name", value);

        assertThrows(BadRequestException.class, () ->
            FhirSearchParameters.validate(
                parameters, Set.of("name")));
    }

    @Test
    void acceptsOrganizationIdentifier() {
        assertEquals("CB-001",
            FhirSearchParameters.organizationIdentifier(
                "CB-001"));
    }

    @Test
    void rejectsIdentifierWithSystem() {
        assertThrows(BadRequestException.class,
            () -> FhirSearchParameters.organizationIdentifier(
                "urn:example|CB-001"));
    }
}

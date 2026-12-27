package se.carebridge.fhir;

import jakarta.ws.rs.BadRequestException;
import jakarta.ws.rs.core.MultivaluedMap;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.DateTimeException;
import java.util.Set;

public final class FhirSearchParameters {

    private FhirSearchParameters() {
    }

    public static void validate(
            MultivaluedMap<String, String> parameters,
            Set<String> supported) {

        parameters.forEach((key, values) -> {

            if (!supported.contains(key)) {
                throw new BadRequestException(
                    "Unsupported FHIR search parameter");
            }

            if (values == null || values.size() != 1) {
                throw new BadRequestException(
                    "Repeated search parameters are not supported");
            }

            String value = values.getFirst();

            if (value == null || value.isBlank() ||
                    value.length() > 200 ||
                    value.contains(",") ||
                    value.contains("\\")) {
                throw new BadRequestException(
                    "Invalid FHIR search parameter");
            }
        });
    }

    public static Long id(String value) {
        if (value == null) {
            return null;
        }

        try {
            if (!value.matches("[0-9]{1,19}")) {
                throw new NumberFormatException();
            }

            long result = Long.parseLong(value);

            if (result <= 0) {
                throw new NumberFormatException();
            }

            return result;

        } catch (NumberFormatException exception) {
            throw new BadRequestException(
                "Invalid resource identifier");
        }
    }

    public static Long reference(
            String value, String resourceType) {

        if (value == null) {
            return null;
        }

        String prefix = resourceType + "/";

        if (value.startsWith(prefix)) {
            value = value.substring(prefix.length());
        }

        return id(value);
    }

    public static Integer birthYear(String value) {
        if (value == null) {
            return null;
        }

        if (!value.matches("[0-9]{4}")) {
            throw new BadRequestException(
                "Only year precision is supported");
        }

        int year = Integer.parseInt(value);

        if (year < 1 || year > 9999) {
            throw new BadRequestException(
                "Invalid birth year");
        }

        return year;
    }

    public static LocalDate date(String value) {
        if (value == null) {
            return null;
        }

        try {
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new DateTimeException("Invalid format");
            }

            LocalDate result = LocalDate.parse(value);

            if (result.getYear() < 1) {
                throw new DateTimeException("Invalid year");
            }

            return result;

        } catch (DateTimeException exception) {
            throw new BadRequestException(
                "Only valid calendar dates are supported");
        }
    }

    public static LocalDateTime dateFrom(String value) {
        LocalDate date = date(value);

        return date == null ? null : date.atStartOfDay();
    }

    public static LocalDateTime dateTo(String value) {
        LocalDate date = date(value);

        return date == null
            ? null
            : date.plusDays(1).atStartOfDay();
    }

    public static int count(String value) {
        return boundedInteger(value, 20, 1, 100);
    }

    public static int offset(String value) {
        return boundedInteger(value, 0, 0, 1_000_000);
    }

    private static int boundedInteger(
            String value,
            int defaultValue,
            int min,
            int max) {

        if (value == null) {
            return defaultValue;
        }

        try {
            if (!value.matches("[0-9]{1,10}")) {
                throw new NumberFormatException();
            }

            int result = Integer.parseInt(value);

            if (result < min || result > max) {
                throw new NumberFormatException();
            }

            return result;

        } catch (NumberFormatException exception) {
            throw new BadRequestException(
                "Invalid pagination parameter");
        }
    }

    public static se.carebridge.appointment.AppointmentStatus
            appointmentStatus(String value) {

        if (value == null) {
            return null;
        }

        return switch (value) {
            case "booked" ->
                se.carebridge.appointment.AppointmentStatus.SCHEDULED;

            case "fulfilled" ->
                se.carebridge.appointment.AppointmentStatus.COMPLETED;

            case "cancelled" ->
                se.carebridge.appointment.AppointmentStatus.CANCELLED;

            default -> throw new BadRequestException(
                "Unsupported FHIR appointment status");
        };
    }

    public static String organizationIdentifier(String value) {
        if (value == null) {
            return null;
        }

        if (value.isBlank() || value.contains("|")) {
            throw new BadRequestException(
                "Only identifier values without a system are supported");
        }

        return value;
    }
}

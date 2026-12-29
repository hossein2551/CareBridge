package se.carebridge.audit.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.rabbitmq.client.AMQP;

import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventParserFieldValidationTest {

    private static final String ROUTING_KEY =
        "appointment.created";

    private static final String INVALID_IDS =
        "Event IDs must be positive integers";

    private static final String INVALID_TEXT_FIELDS =
        "Appointment time and status must be strings";

    @Inject
    AuditEventParser parser;

    @Inject
    ObjectMapper objectMapper;

    private AMQP.BasicProperties properties() {

        return new AMQP.BasicProperties.Builder()
            .messageId(UUID.randomUUID().toString())
            .type("AppointmentCreated")
            .contentType("application/json")
            .contentEncoding("UTF-8")
            .deliveryMode(2)
            .build();
    }

    private ObjectNode validPayload() {

        return objectMapper.createObjectNode()
            .put("appointmentId", 1001L)
            .put("healthcareUnitId", 2001L)
            .put(
                "appointmentTime",
                "2027-01-15T10:30:00"
            )
            .put("status", "SCHEDULED");
    }

    private void assertRejected(
            ObjectNode payload,
            String expectedMessage) {

        byte[] body = payload.toString()
            .getBytes(StandardCharsets.UTF_8);

        InvalidEventException exception = assertThrows(
            InvalidEventException.class,
            () -> parser.parse(
                ROUTING_KEY,
                properties(),
                body
            )
        );

        assertEquals(
            expectedMessage,
            exception.getMessage()
        );
    }

    private void assertInvalidIdTypes(String field) {

        assertRejected(
            validPayload().put(field, "1001"),
            INVALID_IDS
        );

        assertRejected(
            validPayload().put(field, 1001.5),
            INVALID_IDS
        );

        assertRejected(
            validPayload().put(field, 1001.0),
            INVALID_IDS
        );

        assertRejected(
            validPayload().put(field, true),
            INVALID_IDS
        );

        ObjectNode arrayPayload = validPayload();
        arrayPayload.putArray(field).add(1001);

        assertRejected(
            arrayPayload,
            INVALID_IDS
        );

        ObjectNode objectPayload = validPayload();
        objectPayload.putObject(field)
            .put("value", 1001);

        assertRejected(
            objectPayload,
            INVALID_IDS
        );
    }

    private void assertOutOfRangeId(String field) {

        ObjectNode payload = validPayload();

        payload.put(
            field,
            new java.math.BigInteger(
                "9223372036854775808"
            )
        );

        assertRejected(
            payload,
            INVALID_IDS
        );
    }

    @Test
    void shouldRejectMissingAppointmentId() {

        ObjectNode payload = validPayload();

        payload.remove("appointmentId");

        assertRejected(
            payload,
            INVALID_IDS
        );
    }

    @Test
    void shouldRejectNullAppointmentId() {

        assertRejected(
            validPayload().putNull("appointmentId"),
            INVALID_IDS
        );
    }

    @Test
    void shouldRejectNonPositiveAppointmentId() {

        for (long value : new long[]{
                0L,
                -1L,
                Long.MIN_VALUE
        }) {

            assertRejected(
                validPayload().put(
                    "appointmentId",
                    value
                ),
                INVALID_IDS
            );
        }
    }

    @Test
    void shouldRejectIncorrectAppointmentIdTypes() {

        assertInvalidIdTypes("appointmentId");
    }

    @Test
    void shouldRejectAppointmentIdAboveLongRange() {

        assertOutOfRangeId("appointmentId");
    }

    @Test
    void shouldRejectMissingHealthcareUnitId() {

        ObjectNode payload = validPayload();

        payload.remove("healthcareUnitId");

        assertRejected(
            payload,
            INVALID_IDS
        );
    }

    @Test
    void shouldRejectNullHealthcareUnitId() {

        assertRejected(
            validPayload().putNull("healthcareUnitId"),
            INVALID_IDS
        );
    }

    @Test
    void shouldRejectNonPositiveHealthcareUnitId() {

        for (long value : new long[]{
                0L,
                -1L,
                Long.MIN_VALUE
        }) {

            assertRejected(
                validPayload().put(
                    "healthcareUnitId",
                    value
                ),
                INVALID_IDS
            );
        }
    }

    @Test
    void shouldRejectIncorrectHealthcareUnitIdTypes() {

        assertInvalidIdTypes("healthcareUnitId");
    }

    @Test
    void shouldRejectHealthcareUnitIdAboveLongRange() {

        assertOutOfRangeId("healthcareUnitId");
    }

    @Test
    void shouldRejectMissingOrNonTextualAppointmentTime() {

        ObjectNode missing = validPayload();
        missing.remove("appointmentTime");

        assertRejected(
            missing,
            INVALID_TEXT_FIELDS
        );

        assertRejected(
            validPayload().putNull("appointmentTime"),
            INVALID_TEXT_FIELDS
        );

        assertRejected(
            validPayload().put("appointmentTime", 123),
            INVALID_TEXT_FIELDS
        );

        assertRejected(
            validPayload().put("appointmentTime", true),
            INVALID_TEXT_FIELDS
        );

        ObjectNode arrayPayload = validPayload();
        arrayPayload.putArray("appointmentTime")
            .add(2027)
            .add(1)
            .add(15);

        assertRejected(
            arrayPayload,
            INVALID_TEXT_FIELDS
        );
    }

    @Test
    void shouldRejectInvalidAppointmentTime() {

        for (String value : new String[]{
                "",
                " ",
                "invalid-date",
                "2027-02-30T10:30:00",
                "2027-13-15T10:30:00",
                "2027-01-15T25:30:00",
                "2027-01-15T10:61:00",
                "2027-01-15",
                "2027-01-15T10:30:00Z",
                "2027-01-15T10:30:00+01:00",
                "15/01/2027 10:30"
        }) {

            assertRejected(
                validPayload().put(
                    "appointmentTime",
                    value
                ),
                "Invalid appointment time"
            );
        }
    }

    @Test
    void shouldRejectMissingOrNonTextualStatus() {

        ObjectNode missing = validPayload();
        missing.remove("status");

        assertRejected(
            missing,
            INVALID_TEXT_FIELDS
        );

        assertRejected(
            validPayload().putNull("status"),
            INVALID_TEXT_FIELDS
        );

        assertRejected(
            validPayload().put("status", 1),
            INVALID_TEXT_FIELDS
        );

        assertRejected(
            validPayload().put("status", true),
            INVALID_TEXT_FIELDS
        );

        ObjectNode arrayPayload = validPayload();
        arrayPayload.putArray("status")
            .add("SCHEDULED");

        assertRejected(
            arrayPayload,
            INVALID_TEXT_FIELDS
        );
    }

    @Test
    void shouldRejectInvalidStatusValues() {

        for (String value : new String[]{
                "",
                " ",
                "CANCELLED",
                "COMPLETED",
                "PENDING",
                "scheduled",
                "SCHEDULED ",
                "UNKNOWN"
        }) {

            assertRejected(
                validPayload().put("status", value),
                "Invalid event fields: status"
            );
        }
    }
}

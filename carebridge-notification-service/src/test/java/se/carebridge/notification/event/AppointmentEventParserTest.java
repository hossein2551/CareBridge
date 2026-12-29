package se.carebridge.notification.event;

import com.rabbitmq.client.AMQP;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AppointmentEventParserTest {

    @Inject
    AppointmentEventParser parser;

    private static final UUID EVENT_ID = UUID.randomUUID();

    private static final String VALID_JSON = """
        {
            "appointmentId": 999001,
            "healthcareUnitId": 999002,
            "appointmentTime": "2030-01-15T10:00",
            "status": "SCHEDULED"
        }
        """;

    private AMQP.BasicProperties properties(
            String messageId,
            String eventType,
            String contentType,
            String encoding) {

        return new AMQP.BasicProperties.Builder()
            .messageId(messageId)
            .type(eventType)
            .contentType(contentType)
            .contentEncoding(encoding)
            .deliveryMode(2)
            .build();
    }

    private AMQP.BasicProperties validProperties() {
        return properties(
            EVENT_ID.toString(),
            "AppointmentCreated",
            "application/json",
            "UTF-8"
        );
    }

    private byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }

    private void assertInvalidJson(String json) {
        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(
                validProperties(),
                bytes(json)
            )
        );
    }

    @Test
    void shouldParseValidEvent() {
        var result = parser.parse(
            validProperties(),
            bytes(VALID_JSON)
        );

        assertEquals(EVENT_ID, result.eventId());
        assertEquals(999001L, result.event().appointmentId());
        assertEquals(999002L, result.event().healthcareUnitId());

        assertEquals(
            LocalDateTime.of(2030, 1, 15, 10, 0),
            result.event().appointmentTime()
        );

        assertEquals("SCHEDULED", result.event().status());
    }

    @Test
    void shouldRejectMissingProperties() {
        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(null, bytes(VALID_JSON))
        );
    }

    @Test
    void shouldRejectMissingMessageId() {
        var metadata = properties(
            null,
            "AppointmentCreated",
            "application/json",
            "UTF-8"
        );

        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(metadata, bytes(VALID_JSON))
        );
    }

    @Test
    void shouldRejectInvalidUuid() {
        var metadata = properties(
            "invalid-uuid",
            "AppointmentCreated",
            "application/json",
            "UTF-8"
        );

        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(metadata, bytes(VALID_JSON))
        );
    }

    @Test
    void shouldRejectNonCanonicalUuid() {
        var metadata = properties(
            "1-1-1-1-1",
            "AppointmentCreated",
            "application/json",
            "UTF-8"
        );

        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(metadata, bytes(VALID_JSON))
        );
    }

    @Test
    void shouldRejectUnsupportedEventType() {
        var metadata = properties(
            EVENT_ID.toString(),
            "AppointmentCancelled",
            "application/json",
            "UTF-8"
        );

        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(metadata, bytes(VALID_JSON))
        );
    }

    @Test
    void shouldRejectUnsupportedContentType() {
        var metadata = properties(
            EVENT_ID.toString(),
            "AppointmentCreated",
            "text/plain",
            "UTF-8"
        );

        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(metadata, bytes(VALID_JSON))
        );
    }

    @Test
    void shouldRejectUnsupportedEncoding() {
        var metadata = properties(
            EVENT_ID.toString(),
            "AppointmentCreated",
            "application/json",
            "ISO-8859-1"
        );

        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(metadata, bytes(VALID_JSON))
        );
    }

    @Test
    void shouldRejectNullPayload() {
        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(validProperties(), null)
        );
    }

    @Test
    void shouldRejectEmptyPayload() {
        assertInvalidJson("");
    }

    @Test
    void shouldRejectOversizedPayload() {
        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(
                validProperties(),
                new byte[16385]
            )
        );
    }

    @Test
    void shouldRejectMalformedJson() {
        assertInvalidJson("{invalid-json}");
    }

    @Test
    void shouldRejectJsonArray() {
        assertInvalidJson("[]");
    }

    @Test
    void shouldRejectJsonNull() {
        assertInvalidJson("null");
    }

    @Test
    void shouldRejectTrailingJson() {
        assertInvalidJson(VALID_JSON + "{}");
    }

    @Test
    void shouldRejectDuplicateJsonKeys() {
        assertInvalidJson(
            VALID_JSON.replace(
                "\"appointmentId\": 999001",
                "\"appointmentId\": 999001, \"appointmentId\": 999003"
            )
        );
    }

    @Test
    void shouldRejectMissingAppointmentId() {
        assertInvalidJson(
            VALID_JSON.replace(
                "\"appointmentId\": 999001,",
                ""
            )
        );
    }

    @Test
    void shouldRejectNegativeAppointmentId() {
        assertInvalidJson(
            VALID_JSON.replace("999001", "-1")
        );
    }

    @Test
    void shouldRejectZeroHealthcareUnitId() {
        assertInvalidJson(
            VALID_JSON.replace("999002", "0")
        );
    }

    @Test
    void shouldRejectStringAppointmentId() {
        assertInvalidJson(
            VALID_JSON.replace("999001", "\"999001\"")
        );
    }

    @Test
    void shouldRejectDecimalAppointmentId() {
        assertInvalidJson(
            VALID_JSON.replace("999001", "999001.5")
        );
    }

    @Test
    void shouldRejectOverflowingAppointmentId() {
        assertInvalidJson(
            VALID_JSON.replace(
                "999001",
                "9223372036854775808"
            )
        );
    }

    @Test
    void shouldRejectInvalidAppointmentTime() {
        assertInvalidJson(
            VALID_JSON.replace(
                "2030-01-15T10:00",
                "invalid-date"
            )
        );
    }

    @Test
    void shouldRejectNullAppointmentTime() {
        assertInvalidJson(
            VALID_JSON.replace(
                "\"2030-01-15T10:00\"",
                "null"
            )
        );
    }

    @Test
    void shouldRejectInvalidStatus() {
        assertInvalidJson(
            VALID_JSON.replace(
                "SCHEDULED",
                "CANCELLED"
            )
        );
    }

    @Test
    void shouldRejectBlankStatus() {
        assertInvalidJson(
            VALID_JSON.replace("SCHEDULED", "")
        );
    }
}

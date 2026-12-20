package se.carebridge.audit.event;

import com.rabbitmq.client.AMQP;

import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventParserPayloadTest {

    private static final String ROUTING_KEY =
        "appointment.created";

    private static final int MAX_PAYLOAD_BYTES = 16384;

    private static final String VALID_PAYLOAD = """
        {
            "appointmentId": 1001,
            "healthcareUnitId": 2001,
            "appointmentTime": "2027-01-15T10:30:00",
            "status": "SCHEDULED"
        }
        """;

    @Inject
    AuditEventParser parser;

    private AMQP.BasicProperties properties() {

        return new AMQP.BasicProperties.Builder()
            .messageId(UUID.randomUUID().toString())
            .type("AppointmentCreated")
            .contentType("application/json")
            .contentEncoding("UTF-8")
            .deliveryMode(2)
            .build();
    }

    private byte[] bytes(String payload) {
        return payload.getBytes(StandardCharsets.UTF_8);
    }

    private void assertRejected(
            byte[] payload,
            String expectedMessage) {

        InvalidEventException exception = assertThrows(
            InvalidEventException.class,
            () -> parser.parse(
                ROUTING_KEY,
                properties(),
                payload
            )
        );

        assertEquals(
            expectedMessage,
            exception.getMessage()
        );
    }

    private byte[] payloadWithSize(int size) {

        int currentSize = bytes(VALID_PAYLOAD).length;

        if (size < currentSize) {
            throw new IllegalArgumentException(
                "Requested size is too small"
            );
        }

        return bytes(
            VALID_PAYLOAD
                + " ".repeat(size - currentSize)
        );
    }

    @Test
    void shouldRejectNullPayload() {

        assertRejected(
            null,
            "Event payload is empty"
        );
    }

    @Test
    void shouldRejectEmptyPayload() {

        assertRejected(
            new byte[0],
            "Event payload is empty"
        );
    }

    @Test
    void shouldRejectWhitespaceOnlyPayload() {

        assertThrows(
            InvalidEventException.class,
            () -> parser.parse(
                ROUTING_KEY,
                properties(),
                bytes("   \n\t  ")
            )
        );
    }

    @Test
    void shouldRejectPayloadAboveMaximumSize() {

        byte[] payload = payloadWithSize(
            MAX_PAYLOAD_BYTES + 1
        );

        assertEquals(
            16385,
            payload.length
        );

        assertRejected(
            payload,
            "Event payload exceeds maximum size"
        );
    }

    @Test
    void shouldAcceptPayloadAtMaximumSize() {

        byte[] payload = payloadWithSize(
            MAX_PAYLOAD_BYTES
        );

        assertEquals(
            16384,
            payload.length
        );

        var result = assertDoesNotThrow(() ->
            parser.parse(
                ROUTING_KEY,
                properties(),
                payload
            )
        );

        assertEquals(1001L, result.aggregateId());
        assertEquals(2001L, result.healthcareUnitId());
    }

    @Test
    void shouldRejectMalformedJson() {

        assertRejected(
            bytes("{\"appointmentId\":1001,"),
            "Invalid event JSON"
        );
    }

    @Test
    void shouldRejectJsonArray() {

        assertRejected(
            bytes("[" + VALID_PAYLOAD + "]"),
            "Event payload must be a JSON object"
        );
    }

    @Test
    void shouldRejectPrimitiveJsonValues() {

        for (String value : new String[]{
                "null",
                "123",
                "true",
                "\"synthetic-text\""
        }) {

            assertRejected(
                bytes(value),
                "Event payload must be a JSON object"
            );
        }
    }

    @Test
    void shouldRejectDuplicateJsonKeys() {

        String payload = """
            {
                "appointmentId": 1001,
                "appointmentId": 9999,
                "healthcareUnitId": 2001,
                "appointmentTime": "2027-01-15T10:30:00",
                "status": "SCHEDULED"
            }
            """;

        assertRejected(
            bytes(payload),
            "Invalid event JSON"
        );
    }

    @Test
    void shouldRejectTrailingJsonContent() {

        for (String suffix : new String[]{
                "{}",
                "[]",
                "true",
                "123"
        }) {

            assertRejected(
                bytes(VALID_PAYLOAD + suffix),
                "Invalid event JSON"
            );
        }
    }

    @Test
    void shouldRejectMalformedUtf8() {

        byte[] valid = bytes(VALID_PAYLOAD);

        byte[] malformed =
            java.util.Arrays.copyOf(
                valid,
                valid.length + 2
            );

        malformed[valid.length] = (byte) 0xC3;
        malformed[valid.length + 1] = (byte) 0x28;

        assertRejected(
            malformed,
            "Event payload is not valid UTF-8"
        );
    }

    @Test
    void shouldRejectUtf16DeclaredAsUtf8() {

        byte[] payload = VALID_PAYLOAD.getBytes(
            StandardCharsets.UTF_16
        );

        assertRejected(
            payload,
            "Event payload is not valid UTF-8"
        );
    }
}

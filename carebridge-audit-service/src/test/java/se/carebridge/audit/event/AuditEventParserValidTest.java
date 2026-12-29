package se.carebridge.audit.event;

import com.rabbitmq.client.AMQP;

import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventParserValidTest {

    private static final String ROUTING_KEY =
        "appointment.created";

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

    private AMQP.BasicProperties properties(
            String messageId,
            String contentType,
            String contentEncoding) {

        return new AMQP.BasicProperties.Builder()
            .messageId(messageId)
            .type("AppointmentCreated")
            .contentType(contentType)
            .contentEncoding(contentEncoding)
            .deliveryMode(2)
            .build();
    }

    private AMQP.BasicProperties properties(UUID eventId) {

        return properties(
            eventId.toString(),
            "application/json",
            "UTF-8"
        );
    }

    private byte[] bytes(String payload) {
        return payload.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void shouldAcceptValidAppointmentCreatedEvent() {

        UUID eventId = UUID.randomUUID();

        var result = assertDoesNotThrow(() ->
            parser.parse(
                ROUTING_KEY,
                properties(eventId),
                bytes(VALID_PAYLOAD)
            )
        );

        assertNotNull(result);
        assertEquals(eventId, result.eventId());
    }

    @Test
    void shouldExtractCorrectAuditMetadata() {

        UUID eventId = UUID.randomUUID();

        var result = parser.parse(
            ROUTING_KEY,
            properties(eventId),
            bytes(VALID_PAYLOAD)
        );

        assertAll(
            () -> assertEquals(
                eventId, result.eventId()),

            () -> assertEquals(
                "AppointmentCreated", result.eventType()),

            () -> assertEquals(
                "Appointment", result.aggregateType()),

            () -> assertEquals(
                1001L, result.aggregateId()),

            () -> assertEquals(
                "appointment.created", result.routingKey()),

            () -> assertEquals(
                "carebridge-api", result.sourceService()),

            () -> assertEquals(
                2001L, result.healthcareUnitId())
        );
    }

    @Test
    void shouldAcceptUppercaseUuid() {

        UUID eventId = UUID.fromString(
            "abcdef12-abcd-4abc-8abc-abcdef123456"
        );

        var result = parser.parse(
            ROUTING_KEY,
            properties(
                eventId.toString().toUpperCase(Locale.ROOT),
                "application/json",
                "UTF-8"
            ),
            bytes(VALID_PAYLOAD)
        );

        assertEquals(eventId, result.eventId());
    }

    @Test
    void shouldAcceptCaseInsensitiveContentMetadata() {

        UUID eventId = UUID.randomUUID();

        var result = parser.parse(
            ROUTING_KEY,
            properties(
                eventId.toString(),
                "Application/JSON",
                "utf-8"
            ),
            bytes(VALID_PAYLOAD)
        );

        assertEquals(eventId, result.eventId());
    }

    @Test
    void shouldIgnoreUnknownPayloadFields() {

        UUID eventId = UUID.randomUUID();

        String payload = """
            {
                "appointmentId": 1001,
                "healthcareUnitId": 2001,
                "appointmentTime": "2027-01-15T10:30:00",
                "status": "SCHEDULED",
                "sourceService": "untrusted-service",
                "aggregateType": "untrusted-aggregate",
                "extraField": "synthetic-data"
            }
            """;

        var expected = parser.parse(
            ROUTING_KEY,
            properties(eventId),
            bytes(VALID_PAYLOAD)
        );

        var actual = parser.parse(
            ROUTING_KEY,
            properties(eventId),
            bytes(payload)
        );

        assertEquals(expected, actual);

        assertEquals(
            "carebridge-api", actual.sourceService()
        );

        assertEquals(
            "Appointment", actual.aggregateType()
        );
    }

    @Test
    void shouldAcceptMaximumLongIdentifiers() {

        String payload = """
            {
                "appointmentId": 9223372036854775807,
                "healthcareUnitId": 9223372036854775807,
                "appointmentTime": "2027-01-15T10:30:00",
                "status": "SCHEDULED"
            }
            """;

        var result = parser.parse(
            ROUTING_KEY,
            properties(UUID.randomUUID()),
            bytes(payload)
        );

        assertAll(
            () -> assertEquals(
                Long.MAX_VALUE, result.aggregateId()),

            () -> assertEquals(
                Long.MAX_VALUE, result.healthcareUnitId())
        );
    }
}

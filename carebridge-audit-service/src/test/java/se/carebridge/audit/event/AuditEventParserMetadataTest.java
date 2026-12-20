package se.carebridge.audit.event;

import com.rabbitmq.client.AMQP;

import io.quarkus.test.junit.QuarkusTest;

import jakarta.inject.Inject;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@QuarkusTest
class AuditEventParserMetadataTest {

    private static final String ROUTING_KEY =
        "appointment.created";

    private static final byte[] VALID_PAYLOAD = """
        {
            "appointmentId": 1001,
            "healthcareUnitId": 2001,
            "appointmentTime": "2027-01-15T10:30:00",
            "status": "SCHEDULED"
        }
        """.getBytes(StandardCharsets.UTF_8);

    @Inject
    AuditEventParser parser;

    private AMQP.BasicProperties.Builder validProperties() {

        return new AMQP.BasicProperties.Builder()
            .messageId(UUID.randomUUID().toString())
            .type("AppointmentCreated")
            .contentType("application/json")
            .contentEncoding("UTF-8")
            .deliveryMode(2);
    }

    private void assertRejected(
            String routingKey,
            AMQP.BasicProperties properties,
            String expectedMessage) {

        InvalidEventException exception = assertThrows(
            InvalidEventException.class,
            () -> parser.parse(
                routingKey,
                properties,
                VALID_PAYLOAD
            )
        );

        assertEquals(
            expectedMessage,
            exception.getMessage()
        );
    }

    @Test
    void shouldRejectMissingMessageProperties() {

        assertRejected(
            ROUTING_KEY,
            null,
            "Message properties are required"
        );
    }

    @Test
    void shouldRejectMissingMessageId() {

        assertRejected(
            ROUTING_KEY,
            validProperties().messageId(null).build(),
            "Message ID is required"
        );
    }

    @Test
    void shouldRejectBlankMessageId() {

        for (String value : new String[]{"", " ", "   "}) {

            assertRejected(
                ROUTING_KEY,
                validProperties().messageId(value).build(),
                "Message ID is required"
            );
        }
    }

    @Test
    void shouldRejectInvalidUuid() {

        assertRejected(
            ROUTING_KEY,
            validProperties()
                .messageId("invalid-uuid")
                .build(),
            "Message ID must be a valid UUID"
        );
    }

    @Test
    void shouldRejectNonCanonicalUuid() {

        assertRejected(
            ROUTING_KEY,
            validProperties()
                .messageId("1-1-1-1-1")
                .build(),
            "Message ID must be a valid UUID"
        );
    }

    @Test
    void shouldRejectMissingEventType() {

        assertRejected(
            ROUTING_KEY,
            validProperties().type(null).build(),
            "Unsupported event type"
        );
    }

    @Test
    void shouldRejectUnsupportedEventType() {

        for (String value : new String[]{
                "",
                "AppointmentDeleted",
                "appointmentcreated",
                "UnknownEvent"
        }) {

            assertRejected(
                ROUTING_KEY,
                validProperties().type(value).build(),
                "Unsupported event type"
            );
        }
    }

    @Test
    void shouldRejectMissingRoutingKey() {

        assertRejected(
            null,
            validProperties().build(),
            "Unsupported routing key"
        );
    }

    @Test
    void shouldRejectIncorrectRoutingKey() {

        for (String value : new String[]{
                "",
                "appointment.deleted",
                "appointment.updated",
                "Appointment.Created"
        }) {

            assertRejected(
                value,
                validProperties().build(),
                "Unsupported routing key"
            );
        }
    }

    @Test
    void shouldRejectMissingContentType() {

        assertRejected(
            ROUTING_KEY,
            validProperties().contentType(null).build(),
            "Unsupported content type"
        );
    }

    @Test
    void shouldRejectUnsupportedContentType() {

        for (String value : new String[]{
                "",
                "text/plain",
                "application/xml",
                "application/octet-stream"
        }) {

            assertRejected(
                ROUTING_KEY,
                validProperties().contentType(value).build(),
                "Unsupported content type"
            );
        }
    }

    @Test
    void shouldRejectMissingOrUnsupportedContentEncoding() {

        for (String value : new String[]{
                null,
                "",
                "UTF-16",
                "ISO-8859-1",
                "ASCII"
        }) {

            assertRejected(
                ROUTING_KEY,
                validProperties()
                    .contentEncoding(value)
                    .build(),
                "Unsupported content encoding"
            );
        }
    }
}

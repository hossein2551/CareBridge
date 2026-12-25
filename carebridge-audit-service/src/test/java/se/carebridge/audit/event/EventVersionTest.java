package se.carebridge.audit.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class EventVersionTest {

    private ValidatorFactory factory;
    private AuditEventParser parser;

    private final UUID eventId = UUID.randomUUID();

    private final byte[] body = """
        {
          "appointmentId": 1,
          "healthcareUnitId": 2,
          "appointmentTime": "2027-01-15T10:00:00",
          "status": "SCHEDULED"
        }
        """.getBytes(StandardCharsets.UTF_8);

    @BeforeEach
    void setup() {
        factory = Validation.buildDefaultValidatorFactory();

        parser = new AuditEventParser();
        parser.objectMapper = new ObjectMapper()
            .findAndRegisterModules();
        parser.validator = factory.getValidator();
    }

    @AfterEach
    void cleanup() {
        factory.close();
    }

    private AMQP.BasicProperties properties(
            Map<String, Object> headers) {

        return new AMQP.BasicProperties.Builder()
            .messageId(eventId.toString())
            .type("AppointmentCreated")
            .contentType("application/json")
            .contentEncoding("UTF-8")
            .headers(headers)
            .build();
    }

    private UUID parse(Map<String, Object> headers) {
        return parser.parse("appointment.created", properties(headers), body).eventId();
    }

    @Test
    void acceptsLegacyMessageWithoutHeaders() {
        assertEquals(eventId, parse(null));
    }

    @Test
    void acceptsLegacyMessageWithUnrelatedHeaders() {
        assertEquals(eventId,
            parse(Map.of("correlation-id", "test")));
    }

    @ParameterizedTest
    @MethodSource("supportedVersions")
    void acceptsVersionOne(Object version) {
        assertEquals(eventId,
            parse(Map.of("event-version", version)));
    }

    static Stream<Object> supportedVersions() {
        return Stream.of((byte) 1, (short) 1, 1, 1L);
    }

    @ParameterizedTest
    @MethodSource("invalidVersions")
    void rejectsInvalidOrUnsupportedVersion(Object version) {
        assertThrows(InvalidEventException.class,
            () -> parse(Map.of("event-version", version)));
    }

    static Stream<Object> invalidVersions() {
        return Stream.of(0, -1, 2, "1", 1.0);
    }
}

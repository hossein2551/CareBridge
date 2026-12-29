package se.carebridge.audit.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.rabbitmq.client.AMQP;

import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;

import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ConsumerEventContractTest {

    private static final ObjectMapper MAPPER =
            new ObjectMapper().findAndRegisterModules();

    private static JsonSchema schema;
    private static ObjectNode example;

    private ValidatorFactory factory;
    private AuditEventParser parser;

    private final UUID eventId = UUID.randomUUID();

    @BeforeAll
    static void loadContract() throws Exception {

        Path contracts = Path.of("../contracts/events");

        schema = JsonSchemaFactory
                .getInstance(SpecVersion.VersionFlag.V202012)
                .getSchema(MAPPER.readTree(Files.readString(
                        contracts.resolve(
                                "appointment-created-v1.schema.json"
                        )
                )));

        example = (ObjectNode) MAPPER.readTree(Files.readString(
                contracts.resolve(
                        "appointment-created-v1.example.json"
                )
        ));
    }

    @BeforeEach
    void setup() {

        factory = Validation.buildDefaultValidatorFactory();

        parser = new AuditEventParser();
        parser.objectMapper = MAPPER;
        parser.validator = factory.getValidator();
    }

    @AfterEach
    void cleanup() {

        factory.close();
    }

    private UUID parse(ObjectNode event, Integer version)
            throws Exception {

        var properties = new AMQP.BasicProperties.Builder()
                .messageId(eventId.toString())
                .type("AppointmentCreated")
                .contentType("application/json")
                .contentEncoding("UTF-8")
                .deliveryMode(2)
                .headers(version == null
                        ? null
                        : Map.of("event-version", version))
                .build();

        byte[] body = MAPPER.writeValueAsBytes(event);

        return parser.parse("appointment.created", properties, body).eventId();
    }

    @Test
    void shouldAcceptOfficialContract() throws Exception {

        assertTrue(schema.validate(example).isEmpty());

        assertEquals(eventId, parse(example, 1));
    }

    @Test
    void shouldAcceptLegacyEvent() throws Exception {

        assertEquals(eventId, parse(example, null));
    }

    @Test
    void shouldAcceptAdditionalOptionalFields() throws Exception {

        ObjectNode event = example.deepCopy();

        event.put("sourceSystem", "future-integration");
        event.put("correlationId", "contract-test");

        assertTrue(schema.validate(event).isEmpty());

        assertEquals(eventId, parse(event, 1));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "appointmentId",
            "healthcareUnitId",
            "appointmentTime",
            "status"
    })
    void shouldRejectMissingRequiredFields(String field) {

        ObjectNode event = example.deepCopy();
        event.remove(field);

        assertFalse(schema.validate(event).isEmpty());

        assertThrows(
                InvalidEventException.class,
                () -> parse(event, 1)
        );
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2027-02-30T10:00:00",
            "2027-13-15T10:00:00",
            "2027-01-15T25:00:00"
    })
    void shouldRejectNonexistentDateOrTime(String time) {

        ObjectNode event = example.deepCopy();
        event.put("appointmentTime", time);

        assertTrue(schema.validate(event).isEmpty());

        assertThrows(
                InvalidEventException.class,
                () -> parse(event, 1)
        );
    }

    @Test
    void shouldRejectUnsupportedEventVersion() {

        assertTrue(schema.validate(example).isEmpty());

        assertThrows(
                InvalidEventException.class,
                () -> parse(example, 2)
        );
    }

    @Test
    void shouldRejectInvalidStatus() {

        ObjectNode event = example.deepCopy();
        event.put("status", "CANCELLED");

        assertFalse(schema.validate(event).isEmpty());

        assertThrows(
                InvalidEventException.class,
                () -> parse(event, 1)
        );
    }
}

package se.carebridge.notification.contract;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AppointmentEventSchemaTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonSchema schema;
    private static ObjectNode example;

    @BeforeAll
    static void loadContract() throws Exception {

        Path contracts = Path.of(
                "../contracts/events"
        ).toAbsolutePath().normalize();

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

    @Test
    void shouldAcceptOfficialExample() {

        assertTrue(schema.validate(example).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "appointmentId",
            "healthcareUnitId",
            "appointmentTime",
            "status"
    })
    void shouldRejectMissingRequiredField(String field) {

        ObjectNode event = example.deepCopy();
        event.remove(field);

        assertFalse(schema.validate(event).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "appointmentId",
            "healthcareUnitId"
    })
    void shouldRejectNonPositiveIdentifiers(String field) {

        ObjectNode event = example.deepCopy();
        event.put(field, 0);

        assertFalse(schema.validate(event).isEmpty());

        event.put(field, -1);

        assertFalse(schema.validate(event).isEmpty());
    }

    @Test
    void shouldRejectIdentifierWithIncorrectType() {

        ObjectNode event = example.deepCopy();
        event.put("appointmentId", "1001");

        assertFalse(schema.validate(event).isEmpty());
    }

    @Test
    void shouldRejectIdentifierOutsideLongRange() throws Exception {

        ObjectNode event = example.deepCopy();

        event.set(
                "appointmentId",
                MAPPER.readTree("9223372036854775808")
        );

        assertFalse(schema.validate(event).isEmpty());
    }

    @Test
    void shouldRejectUnsupportedStatus() {

        ObjectNode event = example.deepCopy();
        event.put("status", "CANCELLED");

        assertFalse(schema.validate(event).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "invalid-date",
            "2027-01-15",
            "2027-01-15T10:00:00Z",
            "2027-01-15T10:00:00+01:00"
    })
    void shouldRejectIncorrectTimeFormat(String time) {

        ObjectNode event = example.deepCopy();
        event.put("appointmentTime", time);

        assertFalse(schema.validate(event).isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "2027-01-15T10:00",
            "2027-01-15T10:00:00",
            "2027-01-15T10:00:00.123456789"
    })
    void shouldAcceptSupportedTimeFormats(String time) {

        ObjectNode event = example.deepCopy();
        event.put("appointmentTime", time);

        assertTrue(schema.validate(event).isEmpty());
    }

    @Test
    void shouldAcceptAdditionalOptionalFields() {

        ObjectNode event = example.deepCopy();

        event.put("correlationId", "future-correlation-id");
        event.put("sourceSystem", "future-integration");

        assertTrue(schema.validate(event).isEmpty());
    }

    @Test
    void shouldRejectNullRequiredField() {

        ObjectNode event = example.deepCopy();
        event.putNull("appointmentId");

        assertFalse(schema.validate(event).isEmpty());
    }
}

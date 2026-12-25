package se.carebridge.audit.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.AMQP;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Validator;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.UUID;
import java.util.stream.Collectors;

@ApplicationScoped
public class AuditEventParser {

    private static final String EVENT_TYPE =
        "AppointmentCreated";

    private static final String ROUTING_KEY =
        "appointment.created";

    private static final String AGGREGATE_TYPE =
        "Appointment";

    private static final String SOURCE_SERVICE =
        "carebridge-api";

    private static final int MAX_PAYLOAD_BYTES = 16384;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    Validator validator;

    public record ParsedEvent(
        UUID eventId,
        String eventType,
        String aggregateType,
        Long aggregateId,
        String routingKey,
        String sourceService,
        Long healthcareUnitId
    ) {
    }

    public ParsedEvent parse(
            String routingKey,
            AMQP.BasicProperties properties,
            byte[] body) {

        if (properties == null) {
            throw new InvalidEventException(
                "Message properties are required"
            );
        }

        validateEventVersion(properties);

        UUID eventId = parseEventId(
            properties.getMessageId()
        );

        if (!EVENT_TYPE.equals(properties.getType())) {
            throw new InvalidEventException(
                "Unsupported event type"
            );
        }

        if (!ROUTING_KEY.equals(routingKey)) {
            throw new InvalidEventException(
                "Unsupported routing key"
            );
        }

        if (!"application/json".equalsIgnoreCase(
                properties.getContentType())) {
            throw new InvalidEventException(
                "Unsupported content type"
            );
        }

        if (!"UTF-8".equalsIgnoreCase(
                properties.getContentEncoding())) {
            throw new InvalidEventException(
                "Unsupported content encoding"
            );
        }

        if (body == null || body.length == 0) {
            throw new InvalidEventException(
                "Event payload is empty"
            );
        }

        if (body.length > MAX_PAYLOAD_BYTES) {
            throw new InvalidEventException(
                "Event payload exceeds maximum size"
            );
        }

        String json = decodeUtf8(body);

        AppointmentCreatedEvent event = parsePayload(json);

        var violations = validator.validate(event);

        if (!violations.isEmpty()) {

            String fields = violations.stream()
                .map(violation ->
                    violation.getPropertyPath().toString()
                )
                .distinct()
                .sorted()
                .collect(Collectors.joining(", "));

            throw new InvalidEventException(
                "Invalid event fields: " + fields
            );
        }

        return new ParsedEvent(
            eventId,
            EVENT_TYPE,
            AGGREGATE_TYPE,
            event.appointmentId(),
            ROUTING_KEY,
            SOURCE_SERVICE,
            event.healthcareUnitId()
        );
    }

    private AppointmentCreatedEvent parsePayload(
            String json) {

        try {
            JsonNode root = objectMapper
                .readerFor(JsonNode.class)
                .with(
                    DeserializationFeature
                        .FAIL_ON_TRAILING_TOKENS
                )
                .with(
                    DeserializationFeature
                        .FAIL_ON_READING_DUP_TREE_KEY
                )
                .readValue(json);

            if (root == null || !root.isObject()) {
                throw new InvalidEventException(
                    "Event payload must be a JSON object"
                );
            }

            if (!isValidId(root.get("appointmentId"))
                    || !isValidId(
                        root.get("healthcareUnitId"))) {

                throw new InvalidEventException(
                    "Event IDs must be positive integers"
                );
            }

            if (!root.path("appointmentTime").isTextual()
                    || !root.path("status").isTextual()) {

                throw new InvalidEventException(
                    "Appointment time and status must be strings"
                );
            }

            LocalDateTime appointmentTime =
                LocalDateTime.parse(
                    root.get("appointmentTime").textValue(),
                    DateTimeFormatter.ISO_LOCAL_DATE_TIME
                );

            return new AppointmentCreatedEvent(
                root.get("appointmentId").longValue(),
                root.get("healthcareUnitId").longValue(),
                appointmentTime,
                root.get("status").textValue()
            );

        } catch (JsonProcessingException exception) {

            throw new InvalidEventException(
                "Invalid event JSON"
            );

        } catch (DateTimeParseException exception) {

            throw new InvalidEventException(
                "Invalid appointment time"
            );
        }
    }

    private String decodeUtf8(byte[] body) {

        try {
            return StandardCharsets.UTF_8
                .newDecoder()
                .onMalformedInput(
                    CodingErrorAction.REPORT
                )
                .onUnmappableCharacter(
                    CodingErrorAction.REPORT
                )
                .decode(ByteBuffer.wrap(body))
                .toString();

        } catch (CharacterCodingException exception) {

            throw new InvalidEventException(
                "Event payload is not valid UTF-8"
            );
        }
    }

    private boolean isValidId(JsonNode node) {

        return node != null
            && node.isIntegralNumber()
            && node.canConvertToLong()
            && node.longValue() > 0;
    }

    private void validateEventVersion(
            AMQP.BasicProperties properties) {

        var headers = properties.getHeaders();

        // Legacy messages without a version use version 1.
        if (headers == null ||
                !headers.containsKey("event-version")) {
            return;
        }

        Object version = headers.get("event-version");

        if (!(version instanceof Byte
                || version instanceof Short
                || version instanceof Integer
                || version instanceof Long)) {

            throw new InvalidEventException(
                "Invalid event version"
            );
        }

        if (((Number) version).longValue() != 1L) {
            throw new InvalidEventException(
                "Unsupported event version"
            );
        }
    }

    private UUID parseEventId(String messageId) {

        if (messageId == null || messageId.isBlank()) {

            throw new InvalidEventException(
                "Message ID is required"
            );
        }

        try {
            UUID eventId = UUID.fromString(messageId);

            if (!eventId.toString()
                    .equalsIgnoreCase(messageId)) {

                throw new IllegalArgumentException(
                    "Non-canonical UUID"
                );
            }

            return eventId;

        } catch (IllegalArgumentException exception) {

            throw new InvalidEventException(
                "Message ID must be a valid UUID"
            );
        }
    }
}

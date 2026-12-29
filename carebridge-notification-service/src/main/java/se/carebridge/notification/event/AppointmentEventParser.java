package se.carebridge.notification.event;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.rabbitmq.client.AMQP;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.Validator;

import java.util.UUID;
import java.util.stream.Collectors;

@ApplicationScoped
public class AppointmentEventParser {

    private static final String EVENT_TYPE =
            "AppointmentCreated";

    private static final int MAX_PAYLOAD_BYTES = 16384;

    @Inject
    ObjectMapper objectMapper;

    @Inject
    Validator validator;

    public record ParsedEvent(
        UUID eventId,
        AppointmentCreatedEvent event
    ) {
    }

    public ParsedEvent parse(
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

        AppointmentCreatedEvent event;

        try {
            JsonNode root = objectMapper
                .readerFor(JsonNode.class)
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY)
                .readValue(body);

            if (root == null || !root.isObject()) {
                throw new InvalidEventException(
                    "Event payload must be a JSON object"
                );
            }

            if (!isValidId(root.get("appointmentId"))
                    || !isValidId(root.get("healthcareUnitId"))) {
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

            event = objectMapper.treeToValue(
                root,
                AppointmentCreatedEvent.class
            );

        } catch (JsonProcessingException exception) {
            throw new InvalidEventException(
                "Invalid event JSON"
            );
        } catch (java.io.IOException exception) {
            throw new InvalidEventException(
                "Unable to read event payload"
            );
        }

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

        return new ParsedEvent(eventId, event);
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

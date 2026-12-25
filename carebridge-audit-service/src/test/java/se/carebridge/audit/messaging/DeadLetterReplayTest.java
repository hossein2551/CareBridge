package se.carebridge.audit.messaging;

import com.rabbitmq.client.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.io.IOException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeadLetterReplayTest {

    private DeadLetterReplayResource resource;
    private RabbitMqConnectionManager manager;
    private Channel channel;

    @BeforeEach
    void setup() throws Exception {

        manager = mock(RabbitMqConnectionManager.class);
        Connection connection = mock(Connection.class);
        channel = mock(Channel.class);

        when(manager.getConnection()).thenReturn(connection);
        when(connection.createChannel()).thenReturn(channel);

        resource = new DeadLetterReplayResource();
        resource.connectionManager = manager;
    }

    private GetResponse message(boolean validHeaders) {

        var builder = new AMQP.BasicProperties.Builder()
            .messageId("synthetic-event")
            .deliveryMode(2);

        if (validHeaders) {
            builder.headers(Map.of(
                "x-first-death-queue", "carebridge.audit",
                "x-last-death-queue", "carebridge.audit",
                "x-first-death-reason", "rejected",
                "x-last-death-reason", "rejected",
                "event-version", "1",
                "correlation-id", "synthetic-correlation",
                "x-death", List.of(Map.of(
                    "queue", "carebridge.audit",
                    "routing-keys", List.of("appointment.created")
                ))
            ));
        }

        return new GetResponse(
            new Envelope(
                42L, false,
                "carebridge.dead-letter",
                "carebridge.audit.dlq"
            ),
            builder.build(),
            new byte[]{1, 2, 3},
            0
        );
    }

    @Test
    void shouldRejectUnsupportedService() throws Exception {

        try (var response = resource.replay("unknown")) {
            assertEquals(400, response.getStatus());
        assertEquals("application/problem+json",
            response.getMediaType().toString());

        assertEquals("about:blank",
            ((java.util.Map<?, ?>) response.getEntity()).get("type"));

        assertEquals(400,
            ((java.util.Map<?, ?>) response.getEntity()).get("status"));

        assertEquals("Bad Request",
            ((java.util.Map<?, ?>) response.getEntity()).get("title"));

        assertEquals("Unsupported service",
            ((java.util.Map<?, ?>) response.getEntity()).get("detail"));
        }

        verifyNoInteractions(manager);
    }

    @Test
    void shouldNotAcknowledgeWhenPublishFails() throws Exception {

        when(channel.basicGet("carebridge.audit.dlq", false))
            .thenReturn(message(true));

        doThrow(new IOException("Controlled publish failure"))
            .when(channel).basicPublish(
                anyString(), anyString(), eq(true),
                any(AMQP.BasicProperties.class), any(byte[].class)
            );

        try (var response = resource.replay("audit")) {
            assertEquals(503, response.getStatus());
        assertEquals("application/problem+json",
            response.getMediaType().toString());

        assertEquals("about:blank",
            ((java.util.Map<?, ?>) response.getEntity()).get("type"));

        assertEquals(503,
            ((java.util.Map<?, ?>) response.getEntity()).get("status"));

        assertEquals("Service Unavailable",
            ((java.util.Map<?, ?>) response.getEntity()).get("title"));

        assertEquals("Replay unavailable",
            ((java.util.Map<?, ?>) response.getEntity()).get("detail"));
        }

        verify(channel, never()).basicAck(anyLong(), anyBoolean());
        verify(channel).close();
    }

    @Test
    void shouldNotAcknowledgeWhenConfirmationFails()
            throws Exception {

        when(channel.basicGet("carebridge.audit.dlq", false))
            .thenReturn(message(true));

        doThrow(new IOException("Controlled confirmation failure"))
            .when(channel).waitForConfirmsOrDie(5000);

        try (var response = resource.replay("audit")) {
            assertEquals(503, response.getStatus());
        assertEquals("application/problem+json",
            response.getMediaType().toString());

        assertEquals("about:blank",
            ((java.util.Map<?, ?>) response.getEntity()).get("type"));

        assertEquals(503,
            ((java.util.Map<?, ?>) response.getEntity()).get("status"));

        assertEquals("Service Unavailable",
            ((java.util.Map<?, ?>) response.getEntity()).get("title"));

        assertEquals("Replay unavailable",
            ((java.util.Map<?, ?>) response.getEntity()).get("detail"));
        }

        verify(channel, never()).basicAck(anyLong(), anyBoolean());
        verify(channel).close();
    }

    @Test
    void shouldPreserveMessageWithoutOriginalRoutingKey()
            throws Exception {

        when(channel.basicGet("carebridge.audit.dlq", false))
            .thenReturn(message(false));

        try (var response = resource.replay("audit")) {
            assertEquals(503, response.getStatus());
        assertEquals("application/problem+json",
            response.getMediaType().toString());

        assertEquals("about:blank",
            ((java.util.Map<?, ?>) response.getEntity()).get("type"));

        assertEquals(503,
            ((java.util.Map<?, ?>) response.getEntity()).get("status"));

        assertEquals("Service Unavailable",
            ((java.util.Map<?, ?>) response.getEntity()).get("title"));

        assertEquals("Replay unavailable",
            ((java.util.Map<?, ?>) response.getEntity()).get("detail"));
        }

        verify(channel, never()).basicPublish(
            anyString(), anyString(), anyBoolean(),
            any(AMQP.BasicProperties.class), any(byte[].class)
        );

        verify(channel, never()).basicAck(anyLong(), anyBoolean());
        verify(channel).close();
    }

    @Test
    void shouldRequireAdminRole() {

        var roles = DeadLetterReplayResource.class
            .getAnnotation(jakarta.annotation.security.RolesAllowed.class);

        assertNotNull(roles);
        assertArrayEquals(new String[]{"ADMIN"}, roles.value());
    }

    @Test
    void shouldRemoveBrokerHeadersAndPreserveEventMetadata()
            throws Exception {

        GetResponse original = message(true);

        when(channel.basicGet("carebridge.audit.dlq", false))
            .thenReturn(original);

        var properties = org.mockito.ArgumentCaptor.forClass(
            AMQP.BasicProperties.class
        );

        try (var response = resource.replay("audit")) {
            assertEquals(200, response.getStatus());
        }

        var order = inOrder(channel);

        order.verify(channel).basicPublish(
            eq("carebridge.replay.audit"),
            eq("appointment.created"),
            eq(true),
            properties.capture(),
            org.mockito.AdditionalMatchers.aryEq(original.getBody())
        );

        order.verify(channel).waitForConfirmsOrDie(5000);
        order.verify(channel).basicAck(42L, false);

        var published = properties.getValue();
        var headers = published.getHeaders();

        assertEquals("synthetic-event", published.getMessageId());
        assertEquals(2, published.getDeliveryMode());
        assertNull(published.getExpiration());

        assertEquals("1", headers.get("event-version"));
        assertEquals("synthetic-correlation",
            headers.get("correlation-id"));

        assertFalse(headers.keySet().stream().anyMatch(key ->
            key.equals("x-death") ||
            key.startsWith("x-first-death-") ||
            key.startsWith("x-last-death-")
        ));

        assertTrue(original.getProps().getHeaders()
            .containsKey("x-death"));
    }

}

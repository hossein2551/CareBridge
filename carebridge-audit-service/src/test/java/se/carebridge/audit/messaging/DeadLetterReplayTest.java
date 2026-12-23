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
}

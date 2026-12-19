package se.carebridge.messaging;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import com.rabbitmq.client.AuthenticationFailureException;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

class RabbitMqConnectionIT {

    @Test
    void shouldConnectToRabbitMqAndVerifyTopology()
            throws Exception {

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = System.getenv()
            .getOrDefault("RABBITMQ_USER", "carebridge");

        factory.password = Optional.ofNullable(
            System.getenv("RABBITMQ_PASSWORD")
        );

        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;

        try (Connection connection = factory.createConnection();
             Channel channel = connection.createChannel()) {

            assertTrue(connection.isOpen());
            assertTrue(channel.isOpen());

            assertDoesNotThrow(() ->
                channel.exchangeDeclarePassive(
                    "carebridge.events"
                )
            );

            assertDoesNotThrow(() ->
                channel.queueDeclarePassive(
                    "carebridge.notification"
                )
            );

            assertDoesNotThrow(() ->
                channel.queueDeclarePassive(
                    "carebridge.audit"
                )
            );
        }
    }

    @Test
    void shouldRejectConnectionWhenDisabled() {

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.enabled = false;

        IllegalStateException exception = assertThrows(
            IllegalStateException.class,
            factory::createConnection
        );

        assertEquals(
            "RabbitMQ integration is disabled",
            exception.getMessage()
        );
    }

    @Test
    void shouldRejectConnectionWhenPasswordIsMissing() {

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.enabled = true;
        factory.password = Optional.empty();

        IllegalStateException exception = assertThrows(
            IllegalStateException.class,
            factory::createConnection
        );

        assertEquals(
            "RabbitMQ password is not configured",
            exception.getMessage()
        );
    }

    @Test
    void shouldRejectInvalidCredentials() {

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = System.getenv()
            .getOrDefault("RABBITMQ_USER", "carebridge");

        factory.password = Optional.of(
            UUID.randomUUID().toString()
        );

        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;

        assertThrows(
            AuthenticationFailureException.class,
            () -> {
                try (Connection connection =
                         factory.createConnection()) {
                    assertTrue(connection.isOpen());
                }
            }
        );
    }
}
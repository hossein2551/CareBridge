package se.carebridge.audit.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RabbitMqConnectionIT {

    private RabbitMqConnectionFactory factory;

    @BeforeEach
    void configureFactory() {

        String username =
            System.getenv("RABBITMQ_USER");

        String password =
            System.getenv("RABBITMQ_PASSWORD");

        assertNotNull(
            username,
            "RABBITMQ_USER is required"
        );

        assertFalse(
            username.isBlank(),
            "RabbitMQ username must not be blank"
        );

        assertNotNull(
            password,
            "RABBITMQ_PASSWORD is required"
        );

        assertFalse(
            password.isBlank(),
            "RabbitMQ password must not be blank"
        );

        factory = new RabbitMqConnectionFactory();

        factory.enabled = true;
        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = username;
        factory.password = Optional.of(password);
        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
    }

    @Test
    void shouldConnectToIsolatedRabbitMq()
            throws Exception {

        try (Connection connection =
                factory.createConnection()) {

            assertNotNull(connection);
            assertTrue(connection.isOpen());

            assertEquals(
                "carebridge-audit-service",
                connection.getClientProvidedName()
            );

            assertEquals(
                5673,
                connection.getPort()
            );

            System.out.println(
                "Audit RabbitMQ authentication: VERIFIED"
            );

            System.out.println(
                "Isolated AMQP connection: VERIFIED"
            );
        }
    }

    @Test
    void shouldAccessExistingAuditQueue()
            throws Exception {

        try (Connection connection =
                factory.createConnection();

             Channel channel =
                connection.createChannel()) {

            assertNotNull(channel);
            assertTrue(channel.isOpen());

            var queue = channel.queueDeclarePassive(
                "carebridge.audit"
            );

            assertEquals(
                "carebridge.audit",
                queue.getQueue()
            );

            System.out.println(
                "Existing audit queue access: VERIFIED"
            );
        }
    }

    @Test
    void shouldRejectConnectionWhenConsumerDisabled() {

        factory.enabled = false;

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> factory.createConnection()
        );

        assertEquals(
            "Audit RabbitMQ consumer is disabled",
            failure.getMessage()
        );
    }

    @Test
    void shouldRejectMissingPassword() {

        factory.password = Optional.empty();

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> factory.createConnection()
        );

        assertEquals(
            "RabbitMQ password is required",
            failure.getMessage()
        );
    }

    @Test
    void shouldRejectInvalidPort() {

        factory.port = 0;

        IllegalStateException failure = assertThrows(
            IllegalStateException.class,
            () -> factory.createConnection()
        );

        assertEquals(
            "RabbitMQ port is invalid",
            failure.getMessage()
        );
    }
}

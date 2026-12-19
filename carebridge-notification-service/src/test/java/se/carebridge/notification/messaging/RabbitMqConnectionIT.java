package se.carebridge.notification.messaging;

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

        String username = System.getenv("RABBITMQ_USER");
        String password = System.getenv("RABBITMQ_PASSWORD");

        assertNotNull(username);
        assertFalse(username.isBlank());

        assertNotNull(password);
        assertFalse(password.isBlank());

        factory = new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = username;
        factory.password = Optional.of(password);
        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;
    }

    @Test
    void shouldConnectToIsolatedRabbitMqBroker()
            throws Exception {

        try (Connection connection =
                factory.createConnection()) {

            assertTrue(connection.isOpen());
            assertEquals(5673, connection.getPort());

            System.out.println(
                "Notification RabbitMQ connection established on port "
                + connection.getPort()
            );
        }
    }

    @Test
    void shouldUseCorrectConnectionName()
            throws Exception {

        try (Connection connection =
                factory.createConnection()) {

            assertEquals(
                "carebridge-notification-service",
                connection.getClientProvidedName()
            );
        }
    }

    @Test
    void shouldAccessNotificationQueue()
            throws Exception {

        try (
            Connection connection =
                factory.createConnection();

            Channel channel =
                connection.createChannel()
        ) {

            assertTrue(channel.isOpen());

            var queue = channel.queueDeclarePassive(
                "carebridge.notification"
            );

            assertEquals(
                "carebridge.notification",
                queue.getQueue()
            );

            System.out.println(
                "Notification queue verified: "
                + queue.getQueue()
            );
        }
    }

    @Test
    void shouldRejectDisabledConsumer() {

        factory.enabled = false;

        assertThrows(
            IllegalStateException.class,
            factory::createConnection
        );
    }

    @Test
    void shouldRejectMissingPassword() {

        factory.password = Optional.empty();

        assertThrows(
            IllegalStateException.class,
            factory::createConnection
        );
    }
}

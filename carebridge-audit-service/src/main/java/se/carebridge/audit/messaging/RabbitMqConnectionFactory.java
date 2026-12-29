package se.carebridge.audit.messaging;

import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;

import jakarta.enterprise.context.ApplicationScoped;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

@ApplicationScoped
public class RabbitMqConnectionFactory {

    @ConfigProperty(
        name = "carebridge.audit.consumer.enabled",
        defaultValue = "false"
    )
    boolean enabled;

    @ConfigProperty(
        name = "carebridge.rabbitmq.host",
        defaultValue = "127.0.0.1"
    )
    String host;

    @ConfigProperty(
        name = "carebridge.rabbitmq.port",
        defaultValue = "5672"
    )
    int port;

    @ConfigProperty(
        name = "carebridge.rabbitmq.username",
        defaultValue = "carebridge"
    )
    String username;

    @ConfigProperty(
        name = "carebridge.rabbitmq.password"
    )
    Optional<String> password;

    @ConfigProperty(
        name = "carebridge.rabbitmq.virtual-host",
        defaultValue = "/"
    )
    String virtualHost;

    @ConfigProperty(
        name = "carebridge.rabbitmq.connection-timeout",
        defaultValue = "5000"
    )
    int connectionTimeout;

    public Connection createConnection()
            throws IOException, TimeoutException {

        if (!enabled) {

            throw new IllegalStateException(
                "Audit RabbitMQ consumer is disabled"
            );
        }

        validateConfiguration();

        ConnectionFactory factory =
            new ConnectionFactory();

        factory.setHost(host);
        factory.setPort(port);
        factory.setUsername(username);
        factory.setPassword(password.orElseThrow());
        factory.setVirtualHost(virtualHost);

        factory.setConnectionTimeout(
            connectionTimeout
        );

        factory.setHandshakeTimeout(5000);

        factory.setRequestedHeartbeat(30);

        factory.setAutomaticRecoveryEnabled(true);

        factory.setNetworkRecoveryInterval(5000);

        factory.setTopologyRecoveryEnabled(false);

        return factory.newConnection(
            "carebridge-audit-service"
        );
    }

    private void validateConfiguration() {

        if (host == null || host.isBlank()) {

            throw new IllegalStateException(
                "RabbitMQ host is required"
            );
        }

        if (port < 1 || port > 65535) {

            throw new IllegalStateException(
                "RabbitMQ port is invalid"
            );
        }

        if (username == null || username.isBlank()) {

            throw new IllegalStateException(
                "RabbitMQ username is required"
            );
        }

        if (password == null
                || password.filter(
                    value -> !value.isBlank()
                ).isEmpty()) {

            throw new IllegalStateException(
                "RabbitMQ password is required"
            );
        }

        if (virtualHost == null
                || virtualHost.isBlank()) {

            throw new IllegalStateException(
                "RabbitMQ virtual host is required"
            );
        }

        if (connectionTimeout <= 0) {

            throw new IllegalStateException(
                "RabbitMQ connection timeout must be positive"
            );
        }
    }
}

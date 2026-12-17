package se.carebridge.messaging;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.TimeoutException;

import org.eclipse.microprofile.config.inject.ConfigProperty;

import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class RabbitMqConnectionFactory {

    @ConfigProperty(name = "carebridge.rabbitmq.host")
    String host;

    @ConfigProperty(name = "carebridge.rabbitmq.port")
    int port;

    @ConfigProperty(name = "carebridge.rabbitmq.username")
    String username;

    @ConfigProperty(name = "carebridge.rabbitmq.password")
    Optional<String> password;

    @ConfigProperty(name = "carebridge.rabbitmq.virtual-host")
    String virtualHost;

    @ConfigProperty(name = "carebridge.rabbitmq.connection-timeout")
    int connectionTimeout;

    @ConfigProperty(name = "carebridge.rabbitmq.enabled")
    boolean enabled;

    public Connection createConnection()
            throws IOException, TimeoutException {

        if (!enabled) {
            throw new IllegalStateException(
                "RabbitMQ integration is disabled"
            );
        }

        String configuredPassword = password
            .filter(value -> !value.isBlank())
            .orElseThrow(() -> new IllegalStateException(
                "RabbitMQ password is not configured"
            ));

        ConnectionFactory factory = new ConnectionFactory();

        factory.setHost(host);
        factory.setPort(port);
        factory.setUsername(username);
        factory.setPassword(configuredPassword);
        factory.setVirtualHost(virtualHost);

        factory.setConnectionTimeout(connectionTimeout);
        factory.setHandshakeTimeout(connectionTimeout);
        factory.setRequestedHeartbeat(30);

        factory.setAutomaticRecoveryEnabled(true);
        factory.setNetworkRecoveryInterval(5000);
        factory.setTopologyRecoveryEnabled(false);

        return factory.newConnection("carebridge-api");
    }
}
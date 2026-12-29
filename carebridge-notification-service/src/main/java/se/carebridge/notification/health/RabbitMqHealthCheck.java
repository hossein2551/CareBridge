package se.carebridge.notification.health;

import se.carebridge.notification.messaging.RabbitMqConnectionManager;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.eclipse.microprofile.health.HealthCheck;
import org.eclipse.microprofile.health.HealthCheckResponse;
import org.eclipse.microprofile.health.Readiness;

@Readiness
@ApplicationScoped
public class RabbitMqHealthCheck implements HealthCheck {

    @Inject
    RabbitMqConnectionManager connectionManager;

    @ConfigProperty(name = "carebridge.notification.consumer.enabled")
    boolean enabled;

    @Override
    public HealthCheckResponse call() {

        if (!enabled) {
            return HealthCheckResponse.named("rabbitmq")
                .up()
                .withData("enabled", false)
                .build();
        }

        boolean connected = connectionManager.isConnected();

        return HealthCheckResponse.named("rabbitmq")
            .status(connected)
            .withData("enabled", true)
            .withData("connected", connected)
            .build();
    }
}

package se.carebridge.messaging;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.Return;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class RabbitMqPublisher {

    private static final Logger LOG =
        Logger.getLogger(RabbitMqPublisher.class);

    @Inject
    RabbitMqConnectionManager connectionManager;

    @ConfigProperty(name = "carebridge.rabbitmq.exchange")
    String exchange;

    @ConfigProperty(name = "carebridge.rabbitmq.confirm-timeout")
    long confirmTimeout;

    public void publish(
            UUID eventId,
            String routingKey,
            String eventType,
            String payload)
            throws IOException, TimeoutException,
                   InterruptedException {

        Objects.requireNonNull(eventId, "Event ID is required");

        validateRequired(routingKey, "Routing key");
        validateRequired(eventType, "Event type");
        validateRequired(payload, "Payload");

        Connection connection =
            connectionManager.getConnection();

        try (Channel channel = connection.createChannel()) {

            if (channel == null) {
                throw new IOException(
                    "Unable to create RabbitMQ channel"
                );
            }

            AtomicReference<Return> returnedMessage =
                new AtomicReference<>();

            channel.addReturnListener(
                returned -> returnedMessage.set(returned)
            );

            channel.confirmSelect();

            AMQP.BasicProperties properties =
                new AMQP.BasicProperties.Builder()
                    .messageId(eventId.toString())
                    .contentType("application/json")
                    .contentEncoding("UTF-8")
                    .deliveryMode(2)
                    .type(eventType)
                    .build();

            channel.basicPublish(
                exchange,
                routingKey,
                true,
                properties,
                payload.getBytes(StandardCharsets.UTF_8)
            );

            channel.waitForConfirmsOrDie(confirmTimeout);

            Return returned = returnedMessage.get();

            if (returned != null) {
                throw new IOException(
                    "RabbitMQ message was not routed: "
                        + returned.getReplyText()
                );
            }

            LOG.debugf(
                "Event published: id=%s, type=%s",
                eventId,
                eventType
            );
        }
    }

    private void validateRequired(
            String value,
            String fieldName) {

        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(
                fieldName + " is required"
            );
        }
    }
}
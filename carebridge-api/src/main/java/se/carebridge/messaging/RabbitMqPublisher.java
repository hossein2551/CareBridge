package se.carebridge.messaging;

import java.util.HashMap;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;
import org.eclipse.microprofile.faulttolerance.CircuitBreaker;
import org.eclipse.microprofile.faulttolerance.Bulkhead;
import java.time.temporal.ChronoUnit;
import com.rabbitmq.client.ShutdownSignalException;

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

    @Bulkhead(2)
    @CircuitBreaker(
        requestVolumeThreshold = 3,
        failureRatio = 1.0,
        delay = 10,
        delayUnit = ChronoUnit.SECONDS,
        successThreshold = 1,
        failOn = {
            IOException.class,
            TimeoutException.class,
            ShutdownSignalException.class
        }
    )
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

        Span span = GlobalOpenTelemetry
            .getTracer("carebridge.messaging")
            .spanBuilder("appointment.created publish")
            .setSpanKind(SpanKind.PRODUCER)
            .startSpan();

        span.setAttribute("messaging.system", "rabbitmq");
        span.setAttribute("messaging.destination.name", exchange);
        span.setAttribute("messaging.message.id", eventId.toString());

        try (Scope scope = span.makeCurrent()) {

            if (span.getSpanContext().isValid()) {

                Object previousTraceId =
                    org.jboss.logging.MDC.get("traceId");

                Object previousSpanId =
                    org.jboss.logging.MDC.get("spanId");

                try {
                    org.jboss.logging.MDC.put(
                        "traceId",
                        span.getSpanContext().getTraceId()
                    );

                    org.jboss.logging.MDC.put(
                        "spanId",
                        span.getSpanContext().getSpanId()
                    );

                    org.jboss.logging.Logger
                        .getLogger("carebridge.messaging.tracing")
                        .info("CareBridge messaging span started");

                } finally {

                    if (previousTraceId == null) {
                        org.jboss.logging.MDC.remove("traceId");
                    } else {
                        org.jboss.logging.MDC.put(
                            "traceId", previousTraceId
                        );
                    }

                    if (previousSpanId == null) {
                        org.jboss.logging.MDC.remove("spanId");
                    } else {
                        org.jboss.logging.MDC.put(
                            "spanId", previousSpanId
                        );
                    }
                }
            }

        Map<String, Object> messageHeaders = new HashMap<>();
        messageHeaders.put("event-version", 1);

        W3CTraceContextPropagator.getInstance().inject(
            Context.current(),
            messageHeaders,
            Map::put
        );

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
                    .headers(messageHeaders)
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
        } catch (IOException | TimeoutException |
                 InterruptedException | RuntimeException failure) {

            span.setStatus(StatusCode.ERROR);
            span.setAttribute(
                "error.type",
                failure.getClass().getName()
            );

            throw failure;
        } finally {
            span.end();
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
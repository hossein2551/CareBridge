package se.carebridge.audit.messaging;

import org.eclipse.microprofile.openapi.annotations.Operation;
import org.eclipse.microprofile.openapi.annotations.tags.Tag;
import org.eclipse.microprofile.openapi.annotations.responses.APIResponse;
import org.eclipse.microprofile.openapi.annotations.media.Content;
import org.eclipse.microprofile.openapi.annotations.media.Schema;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;

import jakarta.annotation.security.RolesAllowed;
import jakarta.inject.Inject;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import org.jboss.logging.Logger;

import java.util.Map;
import java.util.List;
import java.util.HashMap;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

@Path("/api/admin/dead-letters")
@RolesAllowed("ADMIN")
@Produces(MediaType.APPLICATION_JSON)
@Tag(name = "Dead Letter Administration")
public class DeadLetterReplayResource {

    private static final Logger LOG =
        Logger.getLogger(DeadLetterReplayResource.class);

    private static final Set<String> SERVICES =
        Set.of("notification", "audit");

    @Inject
    RabbitMqConnectionManager connectionManager;

    private String originalRoutingKey(
            GetResponse message, String queue) {

        var headers = message.getProps().getHeaders();

        if (headers != null &&
                headers.get("x-death") instanceof List<?> deaths) {

            for (Object entry : deaths) {

                if (entry instanceof Map<?, ?> death &&
                        queue.equals(String.valueOf(death.get("queue"))) &&
                        death.get("routing-keys") instanceof List<?> keys &&
                        keys.size() == 1) {

                    return String.valueOf(keys.getFirst());
                }
            }
        }

        throw new IllegalStateException(
            "Original routing key unavailable"
        );
    }

    @POST
    @Path("/{service}/replay")
    @Operation(
        operationId = "DeadLetterReplayResource.replay",
        summary = "Replay one dead-letter message to its original service"
    )

    @APIResponse(responseCode = "200",
        description = "Message replayed")
    @APIResponse(responseCode = "204",
        description = "Dead-letter queue is empty")
    @APIResponse(responseCode = "400",
        description = "Unsupported service")
    @APIResponse(responseCode = "503",
        description = "Replay unavailable")
    public Response replay(@PathParam("service") String service) {

        if (!SERVICES.contains(service)) {
            return Response.status(400)
                .type("application/problem+json")
                .entity(Map.of(
                    "type", "about:blank",
                    "title", "Bad Request",
                    "status", 400,
                    "detail", "Unsupported service"
                ))
                .build();
        }

        String queue = "carebridge." + service;
        String deadLetterQueue = queue + ".dlq";

        try (Channel channel =
                connectionManager.getConnection().createChannel()) {

            channel.queueDeclarePassive(queue);
            channel.queueDeclarePassive(deadLetterQueue);

            AtomicBoolean returned = new AtomicBoolean(false);

            channel.addReturnListener(
                message -> returned.set(true)
            );

            channel.confirmSelect();

            GetResponse message =
                channel.basicGet(deadLetterQueue, false);

            if (message == null) {
                return Response.noContent().build();
            }

            long deliveryTag =
                message.getEnvelope().getDeliveryTag();

            Map<String, Object> headers = new HashMap<>();

            if (message.getProps().getHeaders() != null) {
                headers.putAll(message.getProps().getHeaders());
            }

            headers.keySet().removeIf(key ->
                key.equals("x-death") ||
                key.startsWith("x-first-death-") ||
                key.startsWith("x-last-death-")
            );

            AMQP.BasicProperties properties =
                message.getProps().builder()
                    .headers(headers)
                    .deliveryMode(2)
                    .expiration(null)
                    .build();

            channel.basicPublish(
                "carebridge.replay." + service,
                originalRoutingKey(message, queue),
                true,
                properties,
                message.getBody()
            );

            channel.waitForConfirmsOrDie(5000);

            if (returned.get()) {
                throw new IllegalStateException(
                    "Replay message was not routed"
                );
            }

            channel.basicAck(deliveryTag, false);

            LOG.infof(
                "Dead-letter message replayed: service=%s",
                service
            );

            return Response.ok(
                Map.of(
                    "service", service,
                    "status", "REPLAYED"
                )
            ).build();

        } catch (Exception exception) {

            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }

            LOG.errorf(
                "Dead-letter replay failed: service=%s, type=%s",
                service,
                exception.getClass().getSimpleName()
            );

            return Response.status(503)
                .type("application/problem+json")
                .entity(Map.of(
                    "type", "about:blank",
                    "title", "Service Unavailable",
                    "status", 503,
                    "detail", "Replay unavailable"
                ))
                .build();
        }
    }
}

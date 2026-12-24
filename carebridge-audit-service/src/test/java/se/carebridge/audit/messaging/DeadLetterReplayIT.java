package se.carebridge.audit.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class DeadLetterReplayIT {

    private final RabbitMqFailureSupport support =
        new RabbitMqFailureSupport();

    @ParameterizedTest
    @ValueSource(strings = {"notification", "audit"})
    @Timeout(240)
    void shouldDeadLetterAndReplayMessage(String service)
            throws Exception {

        support.verifyHealthy();

        ConnectionFactory factory = new ConnectionFactory();

        factory.setHost("127.0.0.1");
        factory.setPort(5673);
        factory.setUsername(
            System.getenv().getOrDefault(
                "RABBITMQ_USER", "carebridge"
            )
        );
        factory.setPassword(System.getenv("RABBITMQ_PASSWORD"));
        factory.setAutomaticRecoveryEnabled(false);

        String queue = "carebridge." + service;
        String dlq = queue + ".dlq";
        String routingKey = "appointment.created";
        String messageId = UUID.randomUUID().toString();

        byte[] body = "{\"test\":true}"
            .getBytes(StandardCharsets.UTF_8);

        try (Connection connection = factory.newConnection();
             Channel channel = connection.createChannel()) {

            assertEquals(0,
                channel.queueDeclarePassive(queue).getMessageCount());

            assertEquals(0,
                channel.queueDeclarePassive(dlq).getMessageCount());

            assertEquals(0,
                channel.queueDeclarePassive(queue).getConsumerCount());

            try {

                channel.confirmSelect();

                channel.basicPublish(
                    "carebridge.replay." + service,
                    routingKey,
                    true,
                    new AMQP.BasicProperties.Builder()
                        .messageId(messageId)
                        .contentType("application/json")
                        .headers(java.util.Map.of(
                            "event-version", "1",
                            "correlation-id", messageId
                        ))
                        .deliveryMode(2)
                        .build(),
                    body
                );

                channel.waitForConfirmsOrDie(5000);

                GetResponse original = awaitMessage(channel, queue);

                assertEquals(messageId,
                    original.getProps().getMessageId());

                channel.basicReject(
                    original.getEnvelope().getDeliveryTag(),
                    false
                );

                GetResponse deadLetter = awaitMessage(channel, dlq);

                assertEquals(messageId,
                    deadLetter.getProps().getMessageId());

                assertArrayEquals(body, deadLetter.getBody());

                assertNotNull(
                    deadLetter.getProps().getHeaders().get("x-death")
                );

                channel.basicNack(
                    deadLetter.getEnvelope().getDeliveryTag(),
                    false,
                    true
                );

                RabbitMqConnectionManager manager =
                    mock(RabbitMqConnectionManager.class);

                when(manager.getConnection())
                    .thenReturn(connection);

                DeadLetterReplayResource resource =
                    new DeadLetterReplayResource();

                resource.connectionManager = manager;

                try (var response = resource.replay(service)) {
                    assertEquals(200, response.getStatus());
                }

                GetResponse replayed = awaitMessage(channel, queue);

                assertEquals(messageId,
                    replayed.getProps().getMessageId());

                assertEquals(routingKey,
                    replayed.getEnvelope().getRoutingKey());

                assertArrayEquals(body, replayed.getBody());

                var headers = replayed.getProps().getHeaders();

                assertNotNull(headers);

                assertEquals("1",
                    String.valueOf(headers.get("event-version")));

                assertEquals(messageId,
                    String.valueOf(headers.get("correlation-id")));

                assertFalse(headers.keySet().stream().anyMatch(key ->
                    key.equals("x-death") ||
                    key.startsWith("x-first-death-") ||
                    key.startsWith("x-last-death-")
                ));

                channel.basicAck(
                    replayed.getEnvelope().getDeliveryTag(),
                    false
                );

                assertNull(channel.basicGet(dlq, false));

                try (var response = resource.replay(service)) {
                    assertEquals(204, response.getStatus());
                }

                System.out.println(
                    "DLQ AND REPLAY VERIFIED: " + service
                );

            } finally {

                channel.queuePurge(queue);
                channel.queuePurge(dlq);
            }
        }
    }

    private GetResponse awaitMessage(Channel channel, String queue)
            throws Exception {

        long deadline = System.nanoTime()
            + java.time.Duration.ofSeconds(10).toNanos();

        do {

            GetResponse message = channel.basicGet(queue, false);

            if (message != null) {
                return message;
            }

            Thread.sleep(100);

        } while (System.nanoTime() < deadline);

        throw new AssertionError(
            "Message not received from " + queue
        );
    }
}

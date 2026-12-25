package se.carebridge.integration;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.GetResponse;

import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.rabbitmq.RabbitMQContainer;
import org.testcontainers.utility.MountableFile;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@Testcontainers
class RabbitMqTopologyContainerIT {

    @Container
    static final RabbitMQContainer rabbit =
            new RabbitMQContainer("rabbitmq:4.2.9-management")
                    .withCopyFileToContainer(
                            MountableFile.forHostPath(
                                    Path.of(
                                            "../infrastructure/rabbitmq/definitions.json"
                                    ).toAbsolutePath().normalize()
                            ),
                            "/tmp/definitions.json"
                    );

    @Test
    void shouldRouteEventsAndDeadLetterRejectedMessages()
            throws Exception {

        var imported = rabbit.execInContainer(
                "rabbitmqctl",
                "import_definitions",
                "/tmp/definitions.json"
        );

        assertEquals(
                0,
                imported.getExitCode(),
                imported.getStderr()
        );

        var factory = new ConnectionFactory();

        factory.setHost(rabbit.getHost());
        factory.setPort(rabbit.getAmqpPort());
        factory.setUsername(rabbit.getAdminUsername());
        factory.setPassword(rabbit.getAdminPassword());

        String eventId = UUID.randomUUID().toString();
        String routingKey = "appointment.created";

        byte[] body = """
                {"appointmentId":1,"healthcareUnitId":1}
                """.getBytes(StandardCharsets.UTF_8);

        try (var connection = factory.newConnection();
             var channel = connection.createChannel()) {

            channel.confirmSelect();

            var properties = new AMQP.BasicProperties.Builder()
                    .messageId(eventId)
                    .deliveryMode(2)
                    .contentType("application/json")
                    .build();

            channel.basicPublish(
                    "carebridge.events",
                    routingKey,
                    true,
                    properties,
                    body
            );

            channel.waitForConfirmsOrDie(5000);

            for (String service : new String[]{
                    "notification", "audit"
            }) {

                String queue = "carebridge." + service;

                GetResponse received = awaitMessage(channel, queue);

                assertEquals(
                        eventId,
                        received.getProps().getMessageId()
                );

                assertArrayEquals(body, received.getBody());

                channel.basicReject(
                        received.getEnvelope().getDeliveryTag(),
                        false
                );

                GetResponse deadLetter = awaitMessage(
                        channel,
                        queue + ".dlq"
                );

                assertEquals(
                        eventId,
                        deadLetter.getProps().getMessageId()
                );

                assertArrayEquals(body, deadLetter.getBody());

                assertNotNull(deadLetter.getProps().getHeaders());
                assertTrue(
                        deadLetter.getProps().getHeaders()
                                .containsKey("x-death")
                );

                channel.basicAck(
                        deadLetter.getEnvelope().getDeliveryTag(),
                        false
                );

                assertEquals(0, channel.messageCount(queue));
                assertEquals(0, channel.messageCount(queue + ".dlq"));
            }
        }
    }

    @Test
    void shouldPreservePersistentMessagesAcrossBrokerRestart()
            throws Exception {

        var factory = new ConnectionFactory();

        factory.setHost(rabbit.getHost());
        factory.setPort(rabbit.getAmqpPort());
        factory.setUsername(rabbit.getAdminUsername());
        factory.setPassword(rabbit.getAdminPassword());
        factory.setAutomaticRecoveryEnabled(false);

        String queue = "carebridge.persistence." + UUID.randomUUID();
        String eventId = UUID.randomUUID().toString();

        byte[] body = """
                {"appointmentId":42,"healthcareUnitId":1}
                """.getBytes(StandardCharsets.UTF_8);

        try {
            try (var connection = factory.newConnection();
                 var channel = connection.createChannel()) {

                channel.queueDeclare(queue, true, false, false, null);
                channel.confirmSelect();

                channel.basicPublish(
                        "",
                        queue,
                        true,
                        new AMQP.BasicProperties.Builder()
                                .messageId(eventId)
                                .deliveryMode(2)
                                .contentType("application/json")
                                .build(),
                        body
                );

                channel.waitForConfirmsOrDie(5000);
            }

            var stopped = rabbit.execInContainer(
                    "rabbitmqctl", "stop_app"
            );

            assertEquals(0, stopped.getExitCode(), stopped.getStderr());

            var started = rabbit.execInContainer(
                    "rabbitmqctl", "start_app"
            );

            assertEquals(0, started.getExitCode(), started.getStderr());

            try (var connection = factory.newConnection();
                 var channel = connection.createChannel()) {

                GetResponse received = awaitMessage(channel, queue);

                assertEquals(eventId, received.getProps().getMessageId());
                assertEquals(2, received.getProps().getDeliveryMode());
                assertArrayEquals(body, received.getBody());

                channel.basicAck(
                        received.getEnvelope().getDeliveryTag(),
                        false
                );

                assertEquals(0, channel.messageCount(queue));
            }
        } finally {
            try (var connection = factory.newConnection();
                 var channel = connection.createChannel()) {

                channel.queueDelete(queue);
            }
        }
    }

    private GetResponse awaitMessage(
            com.rabbitmq.client.Channel channel,
            String queue
    ) throws Exception {

        for (int attempt = 0; attempt < 100; attempt++) {

            GetResponse message = channel.basicGet(queue, false);

            if (message != null) {
                return message;
            }

            Thread.sleep(100);
        }

        throw new AssertionError(
                "No message received from queue: " + queue
        );
    }
}

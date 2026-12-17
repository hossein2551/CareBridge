package se.carebridge.messaging;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import org.junit.jupiter.api.Test;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.GetResponse;

class RabbitMqPublisherPersistenceIT {

    private static final String TEST_CONTAINER =
        "carebridge-rabbitmq-recovery-test";

    private static final String AUDIT_QUEUE =
        "carebridge.audit";

    private static final String NOTIFICATION_QUEUE =
        "carebridge.notification";

    private static final String PAYLOAD = """
        {
            "appointmentId": 3001,
            "healthcareUnitId": 30,
            "appointmentTime": "2027-01-25T10:00:00",
            "status": "SCHEDULED"
        }
        """;

    @Test
    void shouldPreservePublishedMessagesAfterBrokerRestart()
            throws Exception {

        UUID eventId = UUID.randomUUID();

        RabbitMqConnectionManager manager =
            createConnectionManager();

        try {

            RabbitMqPublisher publisher =
                new RabbitMqPublisher();

            publisher.connectionManager = manager;
            publisher.exchange = "carebridge.events";
            publisher.confirmTimeout = 5000;

            try (Channel channel =
                     manager.getConnection().createChannel()) {

                assertEquals(
                    0,
                    channel.queueDeclarePassive(AUDIT_QUEUE)
                        .getMessageCount()
                );

                assertEquals(
                    0,
                    channel.queueDeclarePassive(NOTIFICATION_QUEUE)
                        .getMessageCount()
                );
            }

            publisher.publish(
                eventId,
                "appointment.created",
                "AppointmentCreated",
                PAYLOAD
            );

            System.out.println(
                "Persistent event successfully published"
            );

            try (Channel channel =
                     manager.getConnection().createChannel()) {

                assertEquals(
                    1,
                    channel.queueDeclarePassive(AUDIT_QUEUE)
                        .getMessageCount()
                );

                assertEquals(
                    1,
                    channel.queueDeclarePassive(NOTIFICATION_QUEUE)
                        .getMessageCount()
                );
            }

            System.out.println(
                "Event present in both queues before restart"
            );

        } finally {
            manager.close();
        }

        try {

            System.out.println("Stopping RabbitMQ test broker");

            runDocker("stop", TEST_CONTAINER);

            long restartStart = System.nanoTime();

            runDocker("start", TEST_CONTAINER);

            RabbitMqConnectionManager recoveredManager =
                createConnectionManager();

            try {

                waitForBroker(recoveredManager, 120);

                System.out.println("RabbitMQ restarted");

                try (Channel channel =
                         recoveredManager.getConnection()
                             .createChannel()) {

                    assertEquals(
                        1,
                        channel.queueDeclarePassive(AUDIT_QUEUE)
                            .getMessageCount()
                    );

                    assertEquals(
                        1,
                        channel.queueDeclarePassive(NOTIFICATION_QUEUE)
                            .getMessageCount()
                    );

                    System.out.println(
                        "Both messages survived broker restart"
                    );

                    GetResponse auditMessage =
                        channel.basicGet(AUDIT_QUEUE, false);

                    GetResponse notificationMessage =
                        channel.basicGet(
                            NOTIFICATION_QUEUE, false
                        );

                    verifyMessage(auditMessage, eventId);
                    verifyMessage(notificationMessage, eventId);

                    channel.basicAck(
                        auditMessage.getEnvelope()
                            .getDeliveryTag(),
                        false
                    );

                    channel.basicAck(
                        notificationMessage.getEnvelope()
                            .getDeliveryTag(),
                        false
                    );

                    assertNull(
                        channel.basicGet(AUDIT_QUEUE, true)
                    );

                    assertNull(
                        channel.basicGet(
                            NOTIFICATION_QUEUE, true
                        )
                    );
                }

                double restartSeconds =
                    (System.nanoTime() - restartStart)
                        / 1_000_000_000.0;

                System.out.printf(
                    "Restart and verification completed in %.2f seconds%n",
                    restartSeconds
                );

                System.out.println(
                    "Original UUID, metadata and payload verified"
                );

                System.out.println(
                    "Both queues are empty after acknowledgement"
                );

            } finally {
                recoveredManager.close();
            }

        } finally {
            runDocker("start", TEST_CONTAINER);
        }
    }

    private RabbitMqConnectionManager createConnectionManager() {

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5673;

        factory.username = System.getenv()
            .getOrDefault("RABBITMQ_USER", "carebridge");

        factory.password = Optional.ofNullable(
            System.getenv("RABBITMQ_PASSWORD")
        );

        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;

        RabbitMqConnectionManager manager =
            new RabbitMqConnectionManager();

        manager.connectionFactory = factory;

        return manager;
    }

    private void verifyMessage(
            GetResponse message,
            UUID eventId) {

        assertNotNull(message);

        assertEquals(
            eventId.toString(),
            message.getProps().getMessageId()
        );

        assertEquals(
            "AppointmentCreated",
            message.getProps().getType()
        );

        assertEquals(
            "application/json",
            message.getProps().getContentType()
        );

        assertEquals(
            "UTF-8",
            message.getProps().getContentEncoding()
        );

        assertEquals(
            2,
            message.getProps().getDeliveryMode()
        );

        assertEquals(
            "appointment.created",
            message.getEnvelope().getRoutingKey()
        );

        assertEquals(
            "carebridge.events",
            message.getEnvelope().getExchange()
        );

        assertEquals(
            PAYLOAD,
            new String(
                message.getBody(),
                StandardCharsets.UTF_8
            )
        );
    }

    private void waitForBroker(
            RabbitMqConnectionManager manager,
            int timeoutSeconds) throws Exception {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(timeoutSeconds);

        Exception lastError = null;

        while (System.nanoTime() < deadline) {

            try {
                manager.getConnection();
                return;

            } catch (IOException |
                     java.util.concurrent.TimeoutException e) {

                lastError = e;
                Thread.sleep(1000);
            }
        }

        throw new IOException(
            "RabbitMQ did not become available",
            lastError
        );
    }

    private void runDocker(String action, String container)
            throws IOException, InterruptedException {

        Process process = new ProcessBuilder(
            "docker", action, container
        )
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.DISCARD)
            .start();

        if (!process.waitFor(90, TimeUnit.SECONDS)) {

            process.destroyForcibly();

            throw new IOException(
                "Docker command timed out: " + action
            );
        }

        if (process.exitValue() != 0) {

            throw new IOException(
                "Docker command failed: " + action
            );
        }
    }
}
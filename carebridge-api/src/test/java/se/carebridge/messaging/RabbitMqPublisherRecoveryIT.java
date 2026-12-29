package se.carebridge.messaging;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;

class RabbitMqPublisherRecoveryIT {

    private static final String TEST_CONTAINER =
        "carebridge-rabbitmq-recovery-test";

    private static final String AUDIT_QUEUE =
        "carebridge.audit";

    private static final String NOTIFICATION_QUEUE =
        "carebridge.notification";

    private static final String PAYLOAD = """
        {
            "appointmentId": 2001,
            "healthcareUnitId": 20,
            "appointmentTime": "2027-01-20T10:00:00",
            "status": "SCHEDULED"
        }
        """;

    @Test
    void shouldPublishAfterRabbitMqRecovery()
            throws Exception {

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

        RabbitMqPublisher publisher =
            new RabbitMqPublisher();

        publisher.connectionManager = manager;
        publisher.exchange = "carebridge.events";
        publisher.confirmTimeout = 5000;

        UUID eventId = UUID.randomUUID();

        try {

            Connection original = manager.getConnection();

            assertTrue(original.isOpen());

            try (Channel channel = original.createChannel()) {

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

            System.out.println("Initial connection established");
            System.out.println("Stopping RabbitMQ test broker");

            runDocker("stop", TEST_CONTAINER);

            assertTrue(
                waitForConnectionState(original, false, 60),
                "Connection loss was not detected"
            );

            assertFalse(manager.isConnected());

            System.out.println("Connection loss detected");

            assertThrows(
                IOException.class,
                () -> publisher.publish(
                    eventId,
                    "appointment.created",
                    "AppointmentCreated",
                    PAYLOAD
                )
            );

            System.out.println(
                "Publishing correctly rejected during outage"
            );

            long recoveryStart = System.nanoTime();

            runDocker("start", TEST_CONTAINER);

            assertTrue(
                waitForConnectionState(original, true, 120),
                "Connection did not recover"
            );

            assertSame(original, manager.getConnection());
            assertTrue(manager.isConnected());

            System.out.println("Connection recovered");

            publisher.publish(
                eventId,
                "appointment.created",
                "AppointmentCreated",
                PAYLOAD
            );

            System.out.println(
                "Event successfully published after recovery"
            );

            try (Channel channel =
                     manager.getConnection().createChannel()) {

                GetResponse auditMessage =
                    channel.basicGet(AUDIT_QUEUE, true);

                GetResponse notificationMessage =
                    channel.basicGet(NOTIFICATION_QUEUE, true);

                verifyMessage(auditMessage, eventId);
                verifyMessage(notificationMessage, eventId);

                assertNull(
                    channel.basicGet(AUDIT_QUEUE, true)
                );

                assertNull(
                    channel.basicGet(NOTIFICATION_QUEUE, true)
                );
            }

            double recoverySeconds =
                (System.nanoTime() - recoveryStart)
                    / 1_000_000_000.0;

            System.out.printf(
                "Recovery and publishing completed in %.2f seconds%n",
                recoverySeconds
            );

            System.out.println(
                "Event verified in both queues"
            );

        } finally {
            try {
                runDocker("start", TEST_CONTAINER);
            } finally {
                manager.close();
            }
        }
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
            2,
            message.getProps().getDeliveryMode()
        );

        assertEquals(
            "application/json",
            message.getProps().getContentType()
        );

        assertEquals(
            "appointment.created",
            message.getEnvelope().getRoutingKey()
        );

        assertEquals(
            PAYLOAD,
            new String(
                message.getBody(),
                StandardCharsets.UTF_8
            )
        );
    }

    private boolean waitForConnectionState(
            Connection connection,
            boolean expectedState,
            int timeoutSeconds)
            throws InterruptedException {

        long deadline = System.nanoTime()
            + TimeUnit.SECONDS.toNanos(timeoutSeconds);

        while (System.nanoTime() < deadline) {

            if (connection.isOpen() == expectedState) {
                return true;
            }

            Thread.sleep(500);
        }

        return connection.isOpen() == expectedState;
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
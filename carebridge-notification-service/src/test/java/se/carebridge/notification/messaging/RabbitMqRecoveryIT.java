package se.carebridge.notification.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

class RabbitMqRecoveryIT {

    private static final String TEST_CONTAINER =
        "carebridge-rabbitmq-recovery-test";

    private RabbitMqConnectionManager manager;

    @BeforeEach
    void configureManager() {

        String username = System.getenv("RABBITMQ_USER");
        String password = System.getenv("RABBITMQ_PASSWORD");

        assertNotNull(username);
        assertFalse(username.isBlank());

        assertNotNull(password);
        assertFalse(password.isBlank());

        RabbitMqConnectionFactory factory =
            new RabbitMqConnectionFactory();

        factory.host = "127.0.0.1";
        factory.port = 5673;
        factory.username = username;
        factory.password = Optional.of(password);
        factory.virtualHost = "/";
        factory.connectionTimeout = 5000;
        factory.enabled = true;

        manager = new RabbitMqConnectionManager();
        manager.connectionFactory = factory;
    }

    @AfterEach
    void cleanup() {

        if (manager != null) {
            manager.close();
        }
    }

    private String docker(String... arguments)
            throws Exception {

        String[] command =
            new String[arguments.length + 1];

        command[0] = "docker";

        System.arraycopy(
            arguments, 0,
            command, 1,
            arguments.length
        );

        Process process = new ProcessBuilder(command)
            .redirectErrorStream(true)
            .start();

        if (!process.waitFor(90, TimeUnit.SECONDS)) {

            process.destroyForcibly();

            throw new IllegalStateException(
                "Docker command timed out"
            );
        }

        String output = new String(
            process.getInputStream().readAllBytes(),
            java.nio.charset.StandardCharsets.UTF_8
        ).trim();

        assertEquals(0, process.exitValue(), output);

        return output;
    }

    private void waitUntil(
            BooleanSupplier condition,
            Duration timeout,
            String message) throws InterruptedException {

        long deadline =
            System.nanoTime() + timeout.toNanos();

        while (System.nanoTime() < deadline) {

            if (condition.getAsBoolean()) {
                return;
            }

            Thread.sleep(250);
        }

        assertTrue(condition.getAsBoolean(), message);
    }

    @Test
    void shouldAutomaticallyRecoverAfterBrokerRestart()
            throws Exception {

        String ports = docker(
            "port",
            TEST_CONTAINER,
            "5672/tcp"
        );

        assertEquals("127.0.0.1:5673", ports);

        assertEquals(
            "healthy",
            docker(
                "inspect",
                "--format",
                "{{.State.Health.Status}}",
                TEST_CONTAINER
            )
        );

        Connection original = manager.getConnection();

        assertTrue(original.isOpen());
        assertEquals(5673, original.getPort());

        System.out.println(
            "Initial notification connection established"
        );

        try {

            docker("stop", TEST_CONTAINER);

            waitUntil(
                () -> !original.isOpen(),
                Duration.ofSeconds(45),
                "Connection did not detect broker outage"
            );

            assertFalse(manager.isConnected());

            assertThrows(
                IOException.class,
                manager::getConnection
            );

            System.out.println(
                "Broker outage detected successfully"
            );

            long recoveryStart = System.nanoTime();

            docker("start", TEST_CONTAINER);

            waitUntil(
                original::isOpen,
                Duration.ofSeconds(120),
                "Automatic connection recovery failed"
            );

            Connection recovered = manager.getConnection();

            assertSame(original, recovered);
            assertTrue(recovered.isOpen());
            assertTrue(manager.isConnected());

            try (Channel channel =
                    recovered.createChannel()) {

                assertTrue(channel.isOpen());

                var queue = channel.queueDeclarePassive(
                    "carebridge.notification"
                );

                assertEquals(
                    "carebridge.notification",
                    queue.getQueue()
                );
            }

            double seconds =
                (System.nanoTime() - recoveryStart)
                / 1_000_000_000.0;

            System.out.printf(
                java.util.Locale.ROOT,
                "Automatic notification connection recovery: %.2f seconds%n",
                seconds
            );

            System.out.println(
                "Original connection object successfully recovered"
            );

        } finally {

            docker("start", TEST_CONTAINER);
        }
    }
}

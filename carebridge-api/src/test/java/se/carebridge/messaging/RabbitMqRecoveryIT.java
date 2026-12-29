package se.carebridge.messaging;

import java.io.IOException;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

class RabbitMqRecoveryIT {

    private static final String TEST_CONTAINER =
        "carebridge-rabbitmq-recovery-test";

    @Test
    void shouldRecoverConnectionAfterBrokerRestart()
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

        try {
            Connection original = manager.getConnection();

            assertTrue(original.isOpen());

            System.out.println("Initial connection established");

            runDocker("stop", TEST_CONTAINER);

            assertTrue(
                waitForConnectionState(original, false, 60),
                "Connection loss was not detected"
            );

            assertFalse(manager.isConnected());

            assertThrows(
                IOException.class,
                manager::getConnection
            );

            System.out.println("Connection loss detected");

            long recoveryStart = System.nanoTime();

            runDocker("start", TEST_CONTAINER);

            assertTrue(
                waitForConnectionState(original, true, 120),
                "Connection did not recover"
            );

            Connection recovered = manager.getConnection();

            assertSame(original, recovered);
            assertTrue(manager.isConnected());

            try (Channel channel = recovered.createChannel()) {

                assertTrue(channel.isOpen());

                channel.exchangeDeclarePassive(
                    "carebridge.events"
                );

                channel.queueDeclarePassive(
                    "carebridge.audit"
                );

                channel.queueDeclarePassive(
                    "carebridge.notification"
                );
            }

            double recoverySeconds =
                (System.nanoTime() - recoveryStart)
                    / 1_000_000_000.0;

            System.out.printf(
                "Recovery completed in %.2f seconds%n",
                recoverySeconds
            );

            System.out.println(
                "Original connection successfully recovered"
            );

        } finally {
            try {
                manager.close();
            } finally {
                runDocker("start", TEST_CONTAINER);
            }
        }
    }
@Test
void shouldCloseManagerDuringBrokerOutage()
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

    try {
        Connection original = manager.getConnection();

        assertTrue(original.isOpen());

        runDocker("stop", TEST_CONTAINER);

        assertTrue(
            waitForConnectionState(original, false, 60),
            "Connection loss was not detected"
        );

        assertFalse(manager.isConnected());

        org.junit.jupiter.api.Assertions.assertDoesNotThrow(
            manager::close
        );

        assertFalse(manager.isConnected());

        assertThrows(
            IllegalStateException.class,
            manager::getConnection
        );

        org.junit.jupiter.api.Assertions.assertDoesNotThrow(
            manager::close
        );

        System.out.println(
            "Manager successfully closed during broker outage"
        );

    } finally {
        try {
            manager.close();
        } finally {
            runDocker("start", TEST_CONTAINER);
        }
    }
}
@Test
void shouldNotRecoverConnectionAfterManagerShutdown()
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

    try {
        Connection original = manager.getConnection();

        assertTrue(original.isOpen());

        runDocker("stop", TEST_CONTAINER);

        assertTrue(
            waitForConnectionState(original, false, 60),
            "Connection loss was not detected"
        );

        manager.close();

        assertFalse(manager.isConnected());

        runDocker("start", TEST_CONTAINER);

        // Verify that the broker is available again.
        try (Connection probe = waitForBroker(factory)) {
            assertTrue(probe.isOpen());
        }

        // Observe the original connection for 20 seconds.
        assertFalse(
            waitForConnectionState(original, true, 20),
            "Closed connection unexpectedly recovered"
        );

        assertFalse(manager.isConnected());

        assertThrows(
            IllegalStateException.class,
            manager::getConnection
        );

        System.out.println(
            "No automatic recovery after manager shutdown"
        );

    } finally {
        try {
            manager.close();
        } finally {
            runDocker("start", TEST_CONTAINER);
        }
    }
}

private Connection waitForBroker(
        RabbitMqConnectionFactory factory)
        throws Exception {

    long deadline = System.nanoTime()
        + TimeUnit.SECONDS.toNanos(120);

    while (System.nanoTime() < deadline) {

        try {
            return factory.createConnection();

        } catch (IOException |
                 java.util.concurrent.TimeoutException e) {

            Thread.sleep(1000);
        }
    }

    throw new IOException(
        "RabbitMQ did not become available"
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
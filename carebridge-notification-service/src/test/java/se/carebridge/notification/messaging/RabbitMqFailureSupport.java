package se.carebridge.notification.messaging;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

final class RabbitMqFailureSupport {

    private static final String TEST_CONTAINER =
        "carebridge-rabbitmq-recovery-test";

    private static final String EXPECTED_PORT =
        "127.0.0.1:5673";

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
            StandardCharsets.UTF_8
        ).trim();

        if (process.exitValue() != 0) {

            throw new IllegalStateException(
                "Docker command failed: " + output
            );
        }

        return output;
    }

    void verifyIsolation() throws Exception {

        String port = docker(
            "port",
            TEST_CONTAINER,
            "5672/tcp"
        );

        if (!EXPECTED_PORT.equals(port)) {

            throw new IllegalStateException(
                "Unexpected RabbitMQ test port: " + port
            );
        }
    }

    void verifyHealthy() throws Exception {

        verifyIsolation();

        long deadline =
            System.nanoTime() + Duration.ofSeconds(120).toNanos();

        String health;

        do {
            health = docker(
                "inspect",
                "--format",
                "{{.State.Health.Status}}",
                TEST_CONTAINER
            );

            if ("healthy".equals(health)) {
                return;
            }

            Thread.sleep(500);

        } while (System.nanoTime() < deadline);

        throw new IllegalStateException(
            "RabbitMQ test container is not healthy: " + health
        );
    }

    void stopBroker() throws Exception {

        verifyHealthy();

        docker("stop", TEST_CONTAINER);

        System.out.println(
            "Isolated RabbitMQ test broker stopped"
        );
    }

    void startBroker() throws Exception {

        docker("start", TEST_CONTAINER);

        verifyIsolation();

        System.out.println(
            "Isolated RabbitMQ test broker started"
        );
    }

    void waitUntil(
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

        if (!condition.getAsBoolean()) {
            throw new AssertionError(message);
        }
    }
}
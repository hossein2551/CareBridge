package se.carebridge.notification.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;

import io.quarkus.test.common.QuarkusTestResourceLifecycleManager;

import java.util.Map;
import java.util.concurrent.TimeUnit;

public class NotificationSchedulerTestResource
        implements QuarkusTestResourceLifecycleManager {

    private ConnectionFactory factory;

    private final String queue =
        "carebridge.notification.scheduler.it."
        + java.util.UUID.randomUUID();

    private final String exchange =
        "carebridge.notification.scheduler.it."
        + java.util.UUID.randomUUID();

    private boolean exchangeCreated;
    private boolean queueCreated;

    @Override
    public Map<String, String> start() {

        try {

            RabbitMqFailureSupport support =
                new RabbitMqFailureSupport();

            support.verifyHealthy();

            String username =
                System.getenv("RABBITMQ_USER");

            String password =
                System.getenv("RABBITMQ_PASSWORD");

            if (username == null || username.isBlank()
                    || password == null || password.isBlank()) {

                throw new IllegalStateException(
                    "RabbitMQ credentials are missing"
                );
            }

            factory = new ConnectionFactory();

            factory.setHost("127.0.0.1");
            factory.setPort(5673);
            factory.setUsername(username);
            factory.setPassword(password);
            factory.setVirtualHost("/");
            factory.setConnectionTimeout(5000);
            factory.setHandshakeTimeout(5000);
            factory.setAutomaticRecoveryEnabled(false);

            try (
                Connection connection =
                    factory.newConnection();

                Channel channel =
                    connection.createChannel()
            ) {

                channel.exchangeDeclare(
                    exchange,
                    "direct",
                    true
                );

                exchangeCreated = true;

                channel.queueDeclare(
                    queue,
                    true,
                    false,
                    false,
                    null
                );

                queueCreated = true;

                channel.queueBind(
                    queue,
                    exchange,
                    "appointment.created"
                );
            }

            System.out.println(
                "Isolated scheduler test topology created"
            );

            return Map.of(
                "carebridge.rabbitmq.host",
                "127.0.0.1",
                "carebridge.rabbitmq.port",
                "5673",
                "carebridge.rabbitmq.queue",
                queue,
                "carebridge.test.scheduler.exchange",
                exchange
            );

        } catch (Exception exception) {

            try {
                stop();
            } catch (RuntimeException cleanupException) {
                exception.addSuppressed(cleanupException);
            }

            throw new IllegalStateException(
                "Could not prepare scheduler test infrastructure",
                exception
            );
        }
    }

    @Override
    public void stop() {

        if (factory == null
                || (!queueCreated && !exchangeCreated)) {

            return;
        }

        try {

            RabbitMqFailureSupport support =
                new RabbitMqFailureSupport();

            support.startBroker();

            Connection cleanupConnection = null;

            long deadline = System.nanoTime()
                + TimeUnit.SECONDS.toNanos(90);

            while (cleanupConnection == null
                    && System.nanoTime() < deadline) {

                try {

                    cleanupConnection =
                        factory.newConnection();

                } catch (Exception exception) {

                    Thread.sleep(1000);
                }
            }

            if (cleanupConnection == null) {

                throw new IllegalStateException(
                    "Could not connect for scheduler test cleanup"
                );
            }

            try (
                Connection connection =
                    cleanupConnection
            ) {

                try {

                    if (queueCreated) {

                        try (
                            Channel channel =
                                connection.createChannel()
                        ) {

                            channel.queueDelete(
                                queue
                            );

                            queueCreated = false;
                        }
                    }

                } finally {

                    if (exchangeCreated) {

                        try (
                            Channel channel =
                                connection.createChannel()
                        ) {

                            channel.exchangeDelete(
                                exchange
                            );

                            exchangeCreated = false;
                        }
                    }
                }
            }

            System.out.println(
                "Scheduler test topology removed"
            );

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            throw new IllegalStateException(
                "Scheduler test cleanup interrupted",
                exception
            );

        } catch (Exception exception) {

            throw new IllegalStateException(
                "Scheduler test cleanup failed",
                exception
            );
        }
    }
}

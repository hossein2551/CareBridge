package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.AdditionalMatchers.aryEq;

class NotificationConsumerIT {

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    void shouldConsumeAndAcknowledgeRealRabbitMqMessage()
            throws Exception {

        String username = System.getenv("RABBITMQ_USER");
        String password = System.getenv("RABBITMQ_PASSWORD");

        assertNotNull(username);
        assertNotNull(password);
        assertFalse(username.isBlank());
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

        RabbitMqConnectionManager manager =
            new RabbitMqConnectionManager();

        manager.connectionFactory = factory;

        NotificationConsumer consumer =
            new NotificationConsumer();

        String queueName =
            "carebridge.notification.it." + UUID.randomUUID();

        CountDownLatch processed = new CountDownLatch(2);

        NotificationMessageHandler handler =
            mock(NotificationMessageHandler.class);

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy =
            new NotificationDeliveryPolicy();

        consumer.enabled = true;
        consumer.queue = queueName;
        consumer.prefetch = 1;

        byte[] body = """
            {
                "appointmentId": 999001,
                "healthcareUnitId": 999002,
                "appointmentTime": "2030-01-15T10:00:00",
                "status": "SCHEDULED"
            }
            """.getBytes(StandardCharsets.UTF_8);

        when(handler.handle(
            eq("appointment.created"),
            any(AMQP.BasicProperties.class),
            any(byte[].class)
        )).thenAnswer(invocation -> {

            processed.countDown();

            return NotificationMessageHandler.Outcome.CREATED;
        });

        try (
            Connection publisherConnection =
                factory.createConnection();

            Channel publisher =
                publisherConnection.createChannel()
        ) {

String exchangeName =
                "carebridge.notification.it." + UUID.randomUUID();





            publisher.queueDeclare(
                queueName,
                false,
                false,
                true,
                null
            );

            publisher.exchangeDeclare(
                exchangeName,
                "direct",
                false,
                true,
                null
            );

            publisher.queueBind(
                queueName,
                exchangeName,
                "appointment.created"
            );

            try {

                consumer.start();

                assertTrue(consumer.isRunning());

                AMQP.BasicProperties properties =
                    new AMQP.BasicProperties.Builder()
                        .messageId(UUID.randomUUID().toString())
                        .type("AppointmentCreated")
                        .contentType("application/json")
                        .contentEncoding("UTF-8")
                        .deliveryMode(2)
                        .build();

                publisher.confirmSelect();

                publisher.basicPublish(
                    exchangeName,
                    "appointment.created",
                    properties,
                    body
                );

                publisher.basicPublish(
                    exchangeName,
                    "appointment.created",
                    properties.builder()
                        .messageId(UUID.randomUUID().toString())
                        .build(),
                    body
                );

                publisher.waitForConfirmsOrDie(5000);

                assertTrue(
                    processed.await(15, TimeUnit.SECONDS),
                    "Consumer did not receive the message"
                );

                boolean acknowledged = false;

                long deadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(15);

                while (System.nanoTime() < deadline) {

                    Process process = new ProcessBuilder(
                        "docker", "exec",
                        "carebridge-rabbitmq-recovery-test",
                        "rabbitmqctl", "-q",
                        "list_queues",
                        "name",
                        "messages_ready",
                        "messages_unacknowledged",
                        "consumers"
                    ).redirectErrorStream(true).start();

                    if (!process.waitFor(5, TimeUnit.SECONDS)) {
                        process.destroyForcibly();
                        throw new IllegalStateException(
                            "Queue inspection timed out"
                        );
                    }

                    String output = new String(
                        process.getInputStream().readAllBytes(),
                        StandardCharsets.UTF_8
                    );

                    assertEquals(0, process.exitValue());

                    for (String line : output.split("\\R")) {

                        String[] columns =
                            line.trim().split("\\s+");

                        if (columns.length == 4
                            && columns[0].equals(queueName)
                            && columns[1].equals("0")
                            && columns[2].equals("0")
                            && columns[3].equals("1")) {

                            acknowledged = true;
                            break;
                        }
                    }

                    if (acknowledged) {
                        break;
                    }

                    Thread.sleep(250);
                }

                assertTrue(
                    acknowledged,
                    "RabbitMQ did not confirm an empty queue"
                );

                System.out.println(
                    "Both messages acknowledged: ready=0, unacked=0"
                );

                consumer.stop();

                verify(handler, times(2)).handle(
                    eq("appointment.created"),
                    any(AMQP.BasicProperties.class),
                    aryEq(body)
                );

                System.out.println(
                    "Real RabbitMQ message delivered and processed"
                );

            } finally {

                consumer.stop();
            }

        } finally {

            consumer.stop();
            manager.close();
        }
    }
}

package se.carebridge.audit.messaging;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.GetResponse;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AuditConsumerRequeueIT {

    @Test
    @Timeout(60)
    void shouldRequeueMessageAfterProcessingFailure()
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

        AuditConsumer consumer =
            new AuditConsumer();

        String queueName =
            "carebridge.audit.requeue.it."
            + UUID.randomUUID();

        String eventId = UUID.randomUUID().toString();

        CountDownLatch received = new CountDownLatch(1);

        AuditMessageHandler handler =
            mock(AuditMessageHandler.class);

        consumer.connectionManager = manager;
        consumer.messageHandler = handler;
        consumer.deliveryPolicy =
            new AuditDeliveryPolicy();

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
            eq(queueName),
            any(AMQP.BasicProperties.class),
            any(byte[].class)
        )).thenAnswer(invocation -> {

            received.countDown();

            return AuditMessageHandler.Outcome.RETRY_REQUIRED;
        });

        try (
            Connection publisherConnection =
                factory.createConnection();

            Channel publisher =
                publisherConnection.createChannel()
        ) {

            publisher.queueDeclare(
                queueName,
                false,
                false,
                false,
                null
            );

            try {

                consumer.start();

                assertTrue(consumer.isRunning());

                AMQP.BasicProperties properties =
                    new AMQP.BasicProperties.Builder()
                        .messageId(eventId)
                        .type("AppointmentCreated")
                        .contentType("application/json")
                        .contentEncoding("UTF-8")
                        .deliveryMode(2)
                        .build();

                publisher.confirmSelect();

                publisher.basicPublish(
                    "",
                    queueName,
                    properties,
                    body
                );

                publisher.waitForConfirmsOrDie(5000);

                assertTrue(
                    received.await(15, TimeUnit.SECONDS),
                    "Consumer did not receive the message"
                );

                long cleanupDeadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(15);

                while (
                    (
                        consumer.getState()
                            != AuditConsumerState.RETRY_WAIT
                        || !consumer.isChannelCleanupComplete()
                    )
                    && System.nanoTime() < cleanupDeadline
                ) {
                    Thread.sleep(100);
                }

                assertEquals(
                    AuditConsumerState.RETRY_WAIT,
                    consumer.getState()
                );

                assertTrue(consumer.isPaused());
                assertFalse(consumer.isRunning());

                assertTrue(
                    consumer.isChannelCleanupComplete(),
                    "Automatic channel cleanup did not complete"
                );

                assertEquals(
                    1,
                    consumer.getRetryAttempts()
                );

                System.out.println(
                    "Automatic channel cleanup: VERIFIED"
                );

                System.out.println(
                    "Retry wait state: VERIFIED"
                );

                GetResponse recovered = null;

                long deadline = System.nanoTime()
                    + TimeUnit.SECONDS.toNanos(15);

                while (System.nanoTime() < deadline) {

                    recovered = publisher.basicGet(
                        queueName,
                        false
                    );

                    if (recovered != null) {
                        break;
                    }

                    Thread.sleep(100);
                }

                assertNotNull(
                    recovered,
                    "Failed message was not requeued"
                );

                assertEquals(
                    eventId,
                    recovered.getProps().getMessageId()
                );

                assertArrayEquals(
                    body,
                    recovered.getBody()
                );

                assertTrue(
                    recovered.getEnvelope().isRedeliver()
                );

                publisher.basicAck(
                    recovered.getEnvelope().getDeliveryTag(),
                    false
                );

                assertNull(
                    publisher.basicGet(queueName, false)
                );

                assertEquals(
                    AuditConsumerState.RETRY_WAIT,
                    consumer.getState()
                );

                System.out.println(
                    "Requeue before manual shutdown: VERIFIED"
                );

                verify(handler, times(1)).handle(
                    eq(queueName),
                    any(AMQP.BasicProperties.class),
                    any(byte[].class)
                );

                System.out.println(
                    "Failed message successfully requeued"
                );

                System.out.println(
                    "Original event ID and payload preserved"
                );

                System.out.println(
                    "Redelivery flag verified"
                );

            } finally {

                consumer.stop();
                manager.close();
                publisher.queueDelete(queueName);
            }

        } finally {

            consumer.stop();
            manager.close();
        }
    }
}
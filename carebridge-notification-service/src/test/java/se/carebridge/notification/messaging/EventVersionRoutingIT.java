package se.carebridge.notification.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.*;
import jakarta.validation.Validation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import se.carebridge.notification.event.AppointmentEventParser;
import se.carebridge.notification.NotificationProcessingService;
import se.carebridge.notification.NotificationProcessingResult;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EventVersionRoutingIT {

    @Test
    @Timeout(240)
    void verifiesVersionCompatibilityAndDeadLetterRouting()
            throws Exception {

        new RabbitMqFailureSupport().verifyHealthy();

        var factory = new ConnectionFactory();

        factory.setHost("127.0.0.1");
        factory.setPort(5673);
        factory.setUsername(System.getenv().getOrDefault(
            "RABBITMQ_USER", "carebridge"));
        factory.setPassword(System.getenv("RABBITMQ_PASSWORD"));
        factory.setAutomaticRecoveryEnabled(false);

        String queue = "carebridge.notification";
        String dlq = queue + ".dlq";
        String exchange = "carebridge.replay.notification";
        String routingKey = "appointment.created";

        byte[] body = """
            {
              "appointmentId": 1,
              "healthcareUnitId": 2,
              "appointmentTime": "2027-01-15T10:00:00",
              "status": "SCHEDULED"
            }
            """.getBytes(StandardCharsets.UTF_8);

        try (var validation = Validation.buildDefaultValidatorFactory();
             var connection = factory.newConnection();
             var channel = connection.createChannel()) {

            var parser = new AppointmentEventParser();

            setField(parser, "objectMapper",
                new ObjectMapper().findAndRegisterModules());

            setField(parser, "validator",
                validation.getValidator());

            var processing = mock(NotificationProcessingService.class);

            when(processing.process(any()))
                .thenReturn(NotificationProcessingResult.CREATED);

            var handler = new NotificationMessageHandler();

            handler.parser = parser;
            handler.processingService = processing;

            assertEquals(0,
                channel.queueDeclarePassive(queue).getMessageCount());
            assertEquals(0,
                channel.queueDeclarePassive(queue).getConsumerCount());
            assertEquals(0,
                channel.queueDeclarePassive(dlq).getMessageCount());
            assertEquals(0,
                channel.queueDeclarePassive(dlq).getConsumerCount());

            channel.confirmSelect();

            // Legacy, explicit V1, unsupported V2, then V1 again.
            Integer[] versions = {null, 1, 2, 1};

            for (Integer version : versions) {

                String id = UUID.randomUUID().toString();

                var properties = new AMQP.BasicProperties.Builder()
                    .messageId(id)
                    .type("AppointmentCreated")
                    .contentType("application/json")
                    .contentEncoding("UTF-8")
                    .deliveryMode(2);

                if (version != null) {
                    properties.headers(Map.of(
                        "event-version", version));
                }

                channel.basicPublish(
                    exchange, routingKey, true,
                    properties.build(), body);

                channel.waitForConfirmsOrDie(5000);

                var message = awaitMessage(channel, queue);

                assertEquals(id,
                    message.getProps().getMessageId());

                var outcome = handler.handle(
                    message.getEnvelope().getRoutingKey(),
                    message.getProps(),
                    message.getBody());

                long tag = message.getEnvelope().getDeliveryTag();

                if (Integer.valueOf(2).equals(version)) {

                    assertEquals(
                        NotificationMessageHandler.Outcome.PERMANENT_FAILURE,
                        outcome);

                    channel.basicReject(tag, false);

                    var rejected = awaitMessage(channel, dlq);

                    assertEquals(id,
                        rejected.getProps().getMessageId());

                    assertEquals(2,
                        rejected.getProps().getHeaders()
                            .get("event-version"));

                    assertNotNull(
                        rejected.getProps().getHeaders()
                            .get("x-death"));

                    assertArrayEquals(body, rejected.getBody());

                    channel.basicAck(
                        rejected.getEnvelope().getDeliveryTag(),
                        false);

                } else {

                    assertEquals(
                        NotificationMessageHandler.Outcome.CREATED,
                        outcome);

                    channel.basicAck(tag, false);
                }
            }

            verify(processing, times(3)).process(any());

            assertNull(channel.basicGet(queue, false));
            assertNull(channel.basicGet(dlq, false));

            System.out.println(
                "VERSION ROUTING AND DLQ VERIFIED: notification");
        }
    }

    private static void setField(
            Object target, String name, Object value)
            throws Exception {

        var field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private GetResponse awaitMessage(
            Channel channel, String queue) throws Exception {

        long deadline = System.nanoTime()
            + java.time.Duration.ofSeconds(15).toNanos();

        do {
            var message = channel.basicGet(queue, false);

            if (message != null) {
                return message;
            }

            Thread.sleep(100);

        } while (System.nanoTime() < deadline);

        throw new AssertionError(
            "Message not received from " + queue);
    }
}

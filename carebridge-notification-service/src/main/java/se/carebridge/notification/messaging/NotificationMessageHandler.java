package se.carebridge.notification.messaging;

import com.rabbitmq.client.AMQP;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import se.carebridge.notification.EventConflictException;
import se.carebridge.notification.NotificationProcessingResult;
import se.carebridge.notification.NotificationProcessingService;
import se.carebridge.notification.event.AppointmentEventParser;
import se.carebridge.notification.event.InvalidEventException;

@ApplicationScoped
public class NotificationMessageHandler {

    private static final Logger LOG =
        Logger.getLogger(NotificationMessageHandler.class);

    @Inject
    AppointmentEventParser parser;

    @Inject
    NotificationProcessingService processingService;

    public enum Outcome {
        CREATED,
        DUPLICATE,
        PERMANENT_FAILURE,
        RETRY_REQUIRED
    }

    public Outcome handle(
            String routingKey,
            AMQP.BasicProperties properties,
            byte[] body) {

        if (!"appointment.created".equals(routingKey)) {

            LOG.warn("Unsupported notification routing key");

            return Outcome.PERMANENT_FAILURE;
        }

        try {

            var parsedEvent = parser.parse(
                properties,
                body
            );

            NotificationProcessingResult result =
                processingService.process(parsedEvent);

            return switch (result) {

                case CREATED -> Outcome.CREATED;

                case DUPLICATE -> Outcome.DUPLICATE;
            };

        } catch (InvalidEventException |
                 EventConflictException exception) {

            LOG.warnf(
                "Permanent notification failure: %s",
                exception.getClass().getSimpleName()
            );

            return Outcome.PERMANENT_FAILURE;

        } catch (RuntimeException exception) {

            LOG.errorf(
                "Notification processing requires retry: %s",
                exception.getClass().getSimpleName()
            );

            return Outcome.RETRY_REQUIRED;
        }
    }
}

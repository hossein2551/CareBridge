package se.carebridge.audit.messaging;

import com.rabbitmq.client.AMQP;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import se.carebridge.audit.event.AuditEventParser;
import se.carebridge.audit.event.AuditEventProcessingService;
import se.carebridge.audit.event.AuditProcessingResult;
import se.carebridge.audit.event.AuditEventConflictException;
import se.carebridge.audit.event.InvalidEventException;

@ApplicationScoped
public class AuditMessageHandler {

    private static final Logger LOG =
        Logger.getLogger(AuditMessageHandler.class);

    @Inject
    AuditEventParser parser;

    @Inject
    AuditEventProcessingService processingService;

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

        try {

            AuditEventParser.ParsedEvent event =
                parser.parse(
                    routingKey,
                    properties,
                    body
                );

            AuditProcessingResult result =
                processingService.process(event);

            if (result == null) {

                throw new IllegalStateException(
                    "Audit processing returned no result"
                );
            }

            return switch (result) {

                case CREATED -> Outcome.CREATED;

                case DUPLICATE -> Outcome.DUPLICATE;
            };

        } catch (InvalidEventException failure) {

            LOG.warn(
                "Invalid audit event rejected"
            );

            return Outcome.PERMANENT_FAILURE;

        } catch (AuditEventConflictException failure) {

            LOG.warn(
                "Conflicting audit event rejected"
            );

            return Outcome.PERMANENT_FAILURE;

        } catch (RuntimeException failure) {

            LOG.warnf(
                "Audit event processing failed (%s). Retry required.",
                failure.getClass().getSimpleName()
            );

            return Outcome.RETRY_REQUIRED;
        }
    }
}

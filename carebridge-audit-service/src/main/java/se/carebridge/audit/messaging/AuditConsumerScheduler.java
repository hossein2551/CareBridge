package se.carebridge.audit.messaging;

import io.quarkus.scheduler.Scheduled;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class AuditConsumerScheduler {

    private static final Logger LOG =
        Logger.getLogger(AuditConsumerScheduler.class);

    @Inject
    AuditConsumer consumer;

    @ConfigProperty(
        name = "carebridge.audit.scheduler.enabled",
        defaultValue = "true"
    )
    boolean schedulerEnabled;

    @ConfigProperty(
        name = "carebridge.audit.consumer.enabled",
        defaultValue = "false"
    )
    boolean consumerEnabled;

    @Scheduled(
        identity = "audit-consumer-maintenance",
        every = "${carebridge.audit.scheduler.interval:1s}",
        concurrentExecution = Scheduled.ConcurrentExecution.SKIP
    )
    void maintainConsumer() {

        if (!schedulerEnabled || !consumerEnabled) {
            return;
        }

        try {

            consumer.maintain();

        } catch (RuntimeException exception) {

            LOG.errorf(
                "Audit consumer maintenance failed: %s",
                exception.getClass().getSimpleName()
            );
        }
    }
}
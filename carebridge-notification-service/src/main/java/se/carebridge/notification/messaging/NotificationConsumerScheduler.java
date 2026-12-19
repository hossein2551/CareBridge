package se.carebridge.notification.messaging;

import io.quarkus.scheduler.Scheduled;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

@ApplicationScoped
public class NotificationConsumerScheduler {

    private static final Logger LOG =
        Logger.getLogger(NotificationConsumerScheduler.class);

    @Inject
    NotificationConsumer consumer;

    @ConfigProperty(
        name = "carebridge.notification.scheduler.enabled",
        defaultValue = "true"
    )
    boolean schedulerEnabled;

    @ConfigProperty(
        name = "carebridge.notification.consumer.enabled",
        defaultValue = "false"
    )
    boolean consumerEnabled;

    @Scheduled(
        identity = "notification-consumer-maintenance",
        every = "${carebridge.notification.scheduler.interval:1s}",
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
                "Notification consumer maintenance failed: %s",
                exception.getClass().getSimpleName()
            );
        }
    }
}
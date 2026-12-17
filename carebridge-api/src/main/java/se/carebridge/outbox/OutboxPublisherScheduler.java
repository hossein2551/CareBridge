package se.carebridge.outbox;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import io.quarkus.scheduler.Scheduled;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

@ApplicationScoped
public class OutboxPublisherScheduler {

    private static final Logger LOG =
        Logger.getLogger(OutboxPublisherScheduler.class);

    @Inject
    OutboxPublishingService publishingService;

    @ConfigProperty(
        name = "carebridge.outbox.publisher.enabled"
    )
    boolean enabled;

    @ConfigProperty(
        name = "carebridge.outbox.publisher.batch-size"
    )
    int batchSize;

    @Scheduled(
        identity = "outbox-publisher",
        every = "{carebridge.outbox.publisher.interval}",
        concurrentExecution = Scheduled.ConcurrentExecution.SKIP
    )
    public void publishPendingEvents() {

        if (!enabled) {
            return;
        }

        if (batchSize <= 0) {

            LOG.error(
                "Outbox publisher batch size must be greater than zero"
            );

            return;
        }

        int publishedCount = 0;

        try {

            for (int i = 0; i < batchSize; i++) {

                OutboxPublishResult result =
                    publishingService.publishNextEventWithRetry();

                if (result == OutboxPublishResult.NO_EVENT
                        || result == OutboxPublishResult.RETRY_SCHEDULED) {
                    break;
                }

                if (result == OutboxPublishResult.PUBLISHED) {
                    publishedCount++;
                }

                // Permanent failures do not block other events.
            }

        } catch (InterruptedException e) {

            Thread.currentThread().interrupt();

            LOG.warn(
                "Outbox publishing was interrupted"
            );

        } catch (Exception e) {

            LOG.warnf(
                "Outbox publishing failed (%s). "
                    + "Remaining events will be retried "
                    + "during a later execution.",
                e.getClass().getSimpleName()
            );

        } finally {

            if (publishedCount > 0) {

                LOG.infof(
                    "Outbox publisher completed: %d event(s) published",
                    publishedCount
                );
            }
        }
    }
}
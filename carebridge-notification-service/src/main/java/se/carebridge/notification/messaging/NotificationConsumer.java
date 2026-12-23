package se.carebridge.notification.messaging;

import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Delivery;

import jakarta.annotation.PreDestroy;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.eclipse.microprofile.config.inject.ConfigProperty;
import org.jboss.logging.Logger;

import java.io.IOException;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicBoolean;

@ApplicationScoped
public class NotificationConsumer {

    private static final Logger LOG =
        Logger.getLogger(NotificationConsumer.class);

    @Inject
    RabbitMqConnectionManager connectionManager;

    @Inject
    NotificationMessageHandler messageHandler;

    @Inject
    NotificationDeliveryPolicy deliveryPolicy;

    @Inject
    NotificationRetryPolicy retryPolicy =
        new NotificationRetryPolicy();

    private NotificationRetryTracker retryTracker;

    private NotificationRetryTracker retryTracker() {

        if (retryTracker == null) {

            retryTracker =
                new NotificationRetryTracker(retryPolicy);
        }

        return retryTracker;
    }

    @ConfigProperty(
        name = "carebridge.notification.consumer.enabled"
    )
    boolean enabled;

    @ConfigProperty(
        name = "carebridge.rabbitmq.queue"
    )
    String queue;

    @ConfigProperty(
        name = "carebridge.notification.consumer.prefetch"
    )
    int prefetch;

    private Channel channel;

    private AtomicBoolean channelInterrupted =
        new AtomicBoolean(false);
    private Future<Boolean> channelCleanup;
    private Channel closingChannel;
    private String consumerTag;
    private boolean paused;

    private NotificationConsumerState state =
        NotificationConsumerState.STOPPED;
    private boolean shuttingDown;

    private final ExecutorService cleanupExecutor =
        Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(
                task,
                "notification-channel-cleanup"
            );

            thread.setDaemon(true);

            return thread;
        });

    public synchronized void start()
            throws IOException, TimeoutException {

        if (!enabled || paused || shuttingDown) {
            return;
        }

        if (!isChannelCleanupComplete()) {
            throw new IOException(
                "Previous notification channel cleanup is incomplete"
            );
        }

        if (channel != null && channel.isOpen()) {
            return;
        }

        if (prefetch < 1) {
            throw new IllegalStateException(
                "Consumer prefetch must be positive"
            );
        }

        Channel newChannel =
            connectionManager.getConnection().createChannel();

        if (newChannel == null) {
            throw new IOException(
                "Unable to allocate notification channel"
            );
        }

        channel = newChannel;

        AtomicBoolean interruption =
            new AtomicBoolean(false);

        channelInterrupted = interruption;

        try {

            newChannel.addShutdownListener(
                cause -> interruption.set(true)
            );

            newChannel.queueDeclarePassive(queue);

            newChannel.basicQos(prefetch);

            consumerTag = newChannel.basicConsume(
                queue,
                false,
                (tag, delivery) ->
                    handleDelivery(newChannel, delivery),
                tag -> handleCancellation(newChannel)
            );

            state = NotificationConsumerState.RUNNING;

            LOG.info("Notification consumer registered");

        } catch (IOException | RuntimeException exception) {

            closeChannel();

            throw exception;
        }
    }

    private synchronized void handleDelivery(
            Channel source,
            Delivery delivery) {

        if (shuttingDown || paused || source != channel
                || channelInterrupted.get()) {
            return;
        }

        try {

            var outcome = messageHandler.handle(
                delivery.getEnvelope().getRoutingKey(),
                delivery.getProperties(),
                delivery.getBody()
            );

            var action = deliveryPolicy.decide(outcome);

            switch (action) {

                case ACKNOWLEDGE -> {

                    source.basicAck(
                        delivery.getEnvelope().getDeliveryTag(),
                        false
                    );

                    retryTracker().reset();

                    LOG.debug(
                        "Notification message acknowledged"
                    );
                }

                case DEAD_LETTER_PERMANENT_FAILURE -> {

                    source.basicReject(
                        delivery.getEnvelope().getDeliveryTag(),
                        false
                    );

                    retryTracker().reset();

                    LOG.warn(
                        "Permanent notification failure rejected for dead-letter routing"
                    );
                }

                case PAUSE_FOR_RETRY ->
                    pause(
                        "Notification retry required",
                        NotificationConsumerState.RETRY_WAIT
                    );
            }

        } catch (IOException | RuntimeException exception) {

            LOG.errorf(
                "Notification delivery interrupted: %s",
                exception.getClass().getSimpleName()
            );

            pause(
                "Delivery interrupted",
                NotificationConsumerState.RETRY_WAIT
            );
        }
    }

    private synchronized void handleCancellation(
            Channel source) {

        if (source != channel || shuttingDown) {
            return;
        }

        pause(
            "Consumer cancelled by broker",
            NotificationConsumerState.RETRY_WAIT
        );
    }

    private void pause(
            String reason,
            NotificationConsumerState nextState) {

        state = nextState;

        paused = true;

        if (nextState == NotificationConsumerState.RETRY_WAIT) {

            long delayMs =
                retryTracker().scheduleRetry();

            LOG.warnf(
                "Notification retry scheduled: attempt=%d, delayMs=%d",
                retryTracker().getRetryAttempts(),
                delayMs
            );
        }

        LOG.warnf(
            "Notification consumer paused: %s",
            reason
        );

        Channel current = channel;

        channel = null;
        consumerTag = null;

        if (current != null) {
            closingChannel = current;

            channelCleanup = cleanupExecutor.submit(
                () -> abortChannel(current)
            );
        }
    }

    public synchronized boolean isChannelCleanupComplete() {

        if (channelCleanup == null) {
            return true;
        }

        if (!channelCleanup.isDone()
                || channelCleanup.isCancelled()) {
            return false;
        }

        try {

            if (!Boolean.TRUE.equals(channelCleanup.get())) {
                return false;
            }

            if (closingChannel != null
                    && closingChannel.isOpen()) {
                return false;
            }

            channelCleanup = null;
            closingChannel = null;

            return true;

        } catch (InterruptedException exception) {

            Thread.currentThread().interrupt();

            return false;

        } catch (java.util.concurrent.ExecutionException exception) {

            LOG.warn("Notification channel cleanup did not complete successfully");

            return false;
        }
    }

    private void retryChannelCleanup() {

        if (closingChannel == null
                || channelCleanup == null
                || !channelCleanup.isDone()
                || shuttingDown) {

            return;
        }

        Channel current = closingChannel;

        long delayMs =
            retryTracker().scheduleRetry();

        LOG.warnf(
            "Notification channel cleanup retry: attempt=%d, delayMs=%d",
            retryTracker().getRetryAttempts(),
            delayMs
        );

        channelCleanup = cleanupExecutor.submit(
            () -> abortChannel(current)
        );
    }

    public synchronized void maintain() {

        if (!enabled || shuttingDown
                || state == NotificationConsumerState.SHUTDOWN
                || state == NotificationConsumerState.PERMANENT_FAILURE) {

            return;
        }

        if (state == NotificationConsumerState.RUNNING) {

            if (isRunning()) {
                return;
            }

            pause(
                "Notification consumer connection unavailable",
                NotificationConsumerState.RETRY_WAIT
            );

            return;
        }

        if (state == NotificationConsumerState.RETRY_WAIT) {

            if (!retryTracker().isRetryDue()) {
                return;
            }

            if (!isChannelCleanupComplete()) {

                retryChannelCleanup();

                return;
            }
        }

        paused = false;

        try {

            start();

        } catch (IOException | TimeoutException | RuntimeException exception) {

            LOG.warnf(
                "Notification consumer registration failed: %s",
                exception.getClass().getSimpleName()
            );

            pause(
                "Notification consumer registration failed",
                NotificationConsumerState.RETRY_WAIT
            );
        }
    }

    public synchronized int getRetryAttempts() {

        return retryTracker().getRetryAttempts();
    }

    public synchronized boolean isRetryDue() {

        return state == NotificationConsumerState.RETRY_WAIT
            && retryTracker().isRetryDue();
    }

    public synchronized NotificationConsumerState getState() {
        return state;
    }

    public synchronized boolean isRunning() {

        return !shuttingDown &&
            !paused &&
            channel != null &&
            !channelInterrupted.get() &&
            channel.isOpen() &&
            consumerTag != null;
    }

    public synchronized boolean isPaused() {
        return paused;
    }

    private void closeChannel() {

        Channel current = channel;

        channel = null;
        consumerTag = null;

        if (current == null) {
            return;
        }

        closingChannel = current;

        channelCleanup = cleanupExecutor.submit(
            () -> abortChannel(current)
        );
    }

    private boolean abortChannel(Channel current) {

        if (current == null) {
            return true;
        }

        try {

            current.abort();

            return true;

        } catch (IOException | RuntimeException exception) {

            LOG.warnf(
                "Notification channel cleanup failed: %s",
                exception.getClass().getSimpleName()
            );

            return false;
        }
    }

    @PreDestroy
    public void stop() {

        Channel current;

        synchronized (this) {

            if (shuttingDown) {
                return;
            }

            shuttingDown = true;
            state = NotificationConsumerState.SHUTDOWN;

            current = channel;

            channel = null;
            consumerTag = null;

            cleanupExecutor.shutdown();
        }

        abortChannel(current);

        try {

            if (!cleanupExecutor.awaitTermination(
                    5, TimeUnit.SECONDS)) {

                cleanupExecutor.shutdownNow();

                if (!cleanupExecutor.awaitTermination(
                        5, TimeUnit.SECONDS)) {

                    LOG.warn(
                        "Notification cleanup executor did not terminate"
                    );
                }
            }

        } catch (InterruptedException exception) {

            cleanupExecutor.shutdownNow();

            Thread.currentThread().interrupt();

            LOG.warn(
                "Notification cleanup interrupted"
            );
        }

        LOG.info("Notification consumer stopped");
    }
}

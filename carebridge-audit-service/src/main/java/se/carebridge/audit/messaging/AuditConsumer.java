package se.carebridge.audit.messaging;

import java.util.Map;
import java.util.Collections;

import com.rabbitmq.client.LongString;

import io.opentelemetry.api.GlobalOpenTelemetry;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.SpanKind;
import io.opentelemetry.api.trace.StatusCode;
import io.opentelemetry.context.Context;
import io.opentelemetry.context.Scope;
import io.opentelemetry.context.propagation.TextMapGetter;
import io.opentelemetry.api.trace.propagation.W3CTraceContextPropagator;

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
public class AuditConsumer {

    private static final Logger LOG =
        Logger.getLogger(AuditConsumer.class);

    @Inject
    RabbitMqConnectionManager connectionManager;

    @Inject
    AuditMessageHandler messageHandler;

    @Inject
    AuditDeliveryPolicy deliveryPolicy;

    @Inject
    AuditRetryPolicy retryPolicy =
        new AuditRetryPolicy();

    private AuditRetryTracker retryTracker;

    private AuditRetryTracker retryTracker() {

        if (retryTracker == null) {

            retryTracker =
                new AuditRetryTracker(retryPolicy);
        }

        return retryTracker;
    }

    @ConfigProperty(
        name = "carebridge.audit.consumer.enabled"
    )
    boolean enabled;

    @ConfigProperty(
        name = "carebridge.rabbitmq.queue"
    )
    String queue;

    @ConfigProperty(
        name = "carebridge.audit.consumer.prefetch"
    )
    int prefetch;

    private Channel channel;

    private AtomicBoolean channelInterrupted =
        new AtomicBoolean(false);
    private Future<Boolean> channelCleanup;
    private Channel closingChannel;
    private String consumerTag;
    private boolean paused;

    private AuditConsumerState state =
        AuditConsumerState.STOPPED;
    private boolean shuttingDown;

    private final ExecutorService cleanupExecutor =
        Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(
                task,
                "audit-channel-cleanup"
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
                "Previous audit channel cleanup is incomplete"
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

        retryPolicy.validateConfiguration();

        Channel newChannel =
            connectionManager.getConnection().createChannel();

        if (newChannel == null) {
            throw new IOException(
                "Unable to allocate audit channel"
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

            state = AuditConsumerState.RUNNING;

            LOG.info("Audit consumer registered");

        } catch (IOException | RuntimeException exception) {

            closeChannel();

            throw exception;
        }
    }

    private static final TextMapGetter<Map<String, Object>> TRACE_GETTER =
        new TextMapGetter<>() {

            @Override
            public Iterable<String> keys(Map<String, Object> carrier) {
                return carrier == null
                    ? Collections.emptyList()
                    : carrier.keySet();
            }

            @Override
            public String get(Map<String, Object> carrier, String key) {

                if (carrier == null) {
                    return null;
                }

                Object value = carrier.get(key);

                if (value instanceof String text) {
                    return text;
                }

                if (value instanceof LongString text) {
                    return text.toString();
                }

                return null;
            }
        };

    private Context extractTraceContext(Delivery delivery) {

        Map<String, Object> headers =
            delivery.getProperties() == null
                ? null
                : delivery.getProperties().getHeaders();

        return W3CTraceContextPropagator.getInstance().extract(
            Context.root(),
            headers,
            TRACE_GETTER
        );
    }

    private synchronized void handleDelivery(
            Channel source,
            Delivery delivery) {

        if (shuttingDown || paused || source != channel
                || channelInterrupted.get()) {
            return;
        }

        Span span = GlobalOpenTelemetry
            .getTracer("carebridge.messaging")
            .spanBuilder("appointment.created process")
            .setParent(extractTraceContext(delivery))
            .setSpanKind(SpanKind.CONSUMER)
            .startSpan();

        span.setAttribute("messaging.system", "rabbitmq");

        if (queue != null) {
            span.setAttribute("messaging.destination.name", queue);
        }

        if (delivery.getProperties() != null
                && delivery.getProperties().getMessageId() != null) {

            span.setAttribute(
                "messaging.message.id",
                delivery.getProperties().getMessageId()
            );
        }

        try (Scope scope = span.makeCurrent()) {

            if (span.getSpanContext().isValid()) {

                Object previousTraceId =
                    org.jboss.logging.MDC.get("traceId");

                Object previousSpanId =
                    org.jboss.logging.MDC.get("spanId");

                try {
                    org.jboss.logging.MDC.put(
                        "traceId",
                        span.getSpanContext().getTraceId()
                    );

                    org.jboss.logging.MDC.put(
                        "spanId",
                        span.getSpanContext().getSpanId()
                    );

                    org.jboss.logging.Logger
                        .getLogger("carebridge.messaging.tracing")
                        .info("CareBridge messaging span started");

                } finally {

                    if (previousTraceId == null) {
                        org.jboss.logging.MDC.remove("traceId");
                    } else {
                        org.jboss.logging.MDC.put(
                            "traceId", previousTraceId
                        );
                    }

                    if (previousSpanId == null) {
                        org.jboss.logging.MDC.remove("spanId");
                    } else {
                        org.jboss.logging.MDC.put(
                            "spanId", previousSpanId
                        );
                    }
                }
            }

            var outcome = messageHandler.handle(
                delivery.getEnvelope().getRoutingKey(),
                delivery.getProperties(),
                delivery.getBody()
            );

            var action = deliveryPolicy.decide(outcome);

            span.setAttribute(
                "carebridge.delivery.action",
                action.name()
            );

            if (!"ACKNOWLEDGE".equals(action.name())) {
                span.setStatus(StatusCode.ERROR);
            }

            switch (action) {

                case ACKNOWLEDGE -> {

                    source.basicAck(
                        delivery.getEnvelope().getDeliveryTag(),
                        false
                    );

                    retryTracker().reset();

                    LOG.debug(
                        "Audit message acknowledged"
                    );
                }

                case DEAD_LETTER_PERMANENT_FAILURE -> {

                    source.basicReject(
                        delivery.getEnvelope().getDeliveryTag(),
                        false
                    );

                    retryTracker().reset();

                    LOG.warn(
                        "Permanent audit failure rejected for dead-letter routing"
                    );
                }

                case PAUSE_FOR_RETRY ->
                    pause(
                        "Audit retry required",
                        AuditConsumerState.RETRY_WAIT
                    );
            }

        } catch (IOException | RuntimeException exception) {

            span.setStatus(StatusCode.ERROR);
            span.setAttribute(
                "error.type",
                exception.getClass().getName()
            );

            LOG.errorf(
                "Audit delivery interrupted: %s",
                exception.getClass().getSimpleName()
            );

            pause(
                "Delivery interrupted",
                AuditConsumerState.RETRY_WAIT
            );
        } finally {
            span.end();
        }
    }

    private synchronized void handleCancellation(
            Channel source) {

        if (source != channel || shuttingDown) {
            return;
        }

        pause(
            "Consumer cancelled by broker",
            AuditConsumerState.RETRY_WAIT
        );
    }

    private void pause(
            String reason,
            AuditConsumerState nextState) {

        state = nextState;

        paused = true;

        if (nextState == AuditConsumerState.RETRY_WAIT) {

            try {

                long delayMs =
                    retryTracker().scheduleRetry();

                LOG.warnf(
                    "Audit retry scheduled: attempt=%d, delayMs=%d",
                    retryTracker().getRetryAttempts(),
                    delayMs
                );

            } catch (RuntimeException exception) {

                state = AuditConsumerState.PERMANENT_FAILURE;

                LOG.errorf(
                    "Audit retry scheduling failed: %s",
                    exception.getClass().getSimpleName()
                );
            }
        }

        LOG.warnf(
            "Audit consumer paused: %s",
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

            LOG.warn("Audit channel cleanup did not complete successfully");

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

        try {

            long delayMs =
                retryTracker().scheduleRetry();

            LOG.warnf(
                "Audit channel cleanup retry: attempt=%d, delayMs=%d",
                retryTracker().getRetryAttempts(),
                delayMs
            );

        } catch (RuntimeException exception) {

            state = AuditConsumerState.PERMANENT_FAILURE;

            paused = true;

            LOG.errorf(
                "Audit cleanup retry scheduling failed: %s",
                exception.getClass().getSimpleName()
            );
        }

        channelCleanup = cleanupExecutor.submit(
            () -> abortChannel(current)
        );
    }

    public synchronized void maintain() {

        if (!enabled || shuttingDown
                || state == AuditConsumerState.SHUTDOWN
                || state == AuditConsumerState.PERMANENT_FAILURE) {

            return;
        }

        if (state == AuditConsumerState.RUNNING) {

            if (isRunning()) {
                return;
            }

            pause(
                "Audit consumer connection unavailable",
                AuditConsumerState.RETRY_WAIT
            );

            return;
        }

        if (state == AuditConsumerState.RETRY_WAIT) {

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
                "Audit consumer registration failed: %s",
                exception.getClass().getSimpleName()
            );

            pause(
                "Audit consumer registration failed",
                AuditConsumerState.RETRY_WAIT
            );
        }
    }

    public synchronized int getRetryAttempts() {

        return retryTracker().getRetryAttempts();
    }

    public synchronized boolean isRetryDue() {

        return state == AuditConsumerState.RETRY_WAIT
            && retryTracker().isRetryDue();
    }

    public synchronized AuditConsumerState getState() {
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
                "Audit channel cleanup failed: %s",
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
            state = AuditConsumerState.SHUTDOWN;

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
                        "Audit cleanup executor did not terminate"
                    );
                }
            }

        } catch (InterruptedException exception) {

            cleanupExecutor.shutdownNow();

            Thread.currentThread().interrupt();

            LOG.warn(
                "Audit cleanup interrupted"
            );
        }

        LOG.info("Audit consumer stopped");
    }
}

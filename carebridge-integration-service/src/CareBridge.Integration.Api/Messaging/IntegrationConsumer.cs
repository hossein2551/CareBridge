using System.Diagnostics;
using CareBridge.Integration.Application.Contracts;
using Prometheus;
using CareBridge.Integration.Api.Monitoring;
using CareBridge.Integration.Api.Health;
using CareBridge.Integration.Application.Interfaces;
using CareBridge.Integration.Infrastructure.Messaging;
using Microsoft.Extensions.Options;
using RabbitMQ.Client;
using RabbitMQ.Client.Events;

namespace CareBridge.Integration.Api.Messaging;

public sealed class IntegrationConsumer(
    IServiceScopeFactory scopeFactory,
    IOptions<RabbitMqOptions> options,
    AppointmentEventParser parser,
    IIntegrationCommitBarrier commitBarrier,
    ConsumerConnectionState connectionState, ILogger<IntegrationConsumer> logger)
    : BackgroundService
{
    private readonly RabbitMqOptions settings = options.Value;
    private int retryAttempts;

    protected override async Task ExecuteAsync(
        CancellationToken stoppingToken)
    {
        if (!settings.ConsumerEnabled)
        {
            logger.LogInformation("Integration consumer disabled");
            return;
        }

        while (!stoppingToken.IsCancellationRequested)
        {
            try
            {
                await ConsumeAsync(stoppingToken);
            }
            catch (OperationCanceledException)
                when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
            catch (Exception exception)
            {
                if (!stoppingToken.IsCancellationRequested)
                IntegrationMetrics.ConnectionFailures.Inc();

                logger.LogWarning(
                    "Integration consumer interrupted: {ErrorType}",
                    exception.GetType().Name);
            }

            if (stoppingToken.IsCancellationRequested)
                break;

            var attempt = Math.Min(
                Interlocked.Increment(ref retryAttempts), 30);

            var delay = Math.Min(
                settings.RetryMaxDelayMs,
                settings.RetryInitialDelayMs *
                Math.Pow(settings.RetryMultiplier, attempt - 1));

            var jitter = 1 +
                (Random.Shared.NextDouble() * 2 - 1) *
                settings.RetryJitter;

            var delayMs = Math.Clamp(
                delay * jitter,
                1,
                settings.RetryMaxDelayMs);

            logger.LogWarning(
                "Integration retry scheduled: attempt={Attempt}, delayMs={Delay}",
                attempt, delayMs);

            try
            {
                await Task.Delay(
                    TimeSpan.FromMilliseconds(delayMs),
                    stoppingToken);
            }
            catch (OperationCanceledException)
                when (stoppingToken.IsCancellationRequested)
            {
                break;
            }
        }
    }

    private async Task ConsumeAsync(CancellationToken stoppingToken)
    {
        var factory = new ConnectionFactory
        {
            HostName = settings.Host,
            Port = settings.Port,
            UserName = settings.Username,
            Password = settings.Password,
            VirtualHost = settings.VirtualHost,
            AutomaticRecoveryEnabled = false,
            ConsumerDispatchConcurrency = 1,
            RequestedHeartbeat = TimeSpan.FromSeconds(15),
            RequestedConnectionTimeout = TimeSpan.FromSeconds(10)
        };

        await using var connection =
            await factory.CreateConnectionAsync(stoppingToken);

        await using var channel =
            await connection.CreateChannelAsync(
                cancellationToken: stoppingToken);

        await channel.QueueDeclarePassiveAsync(
            settings.Queue, stoppingToken);

        await channel.BasicQosAsync(
            0, settings.PrefetchCount, false, stoppingToken);

        var interrupted = new TaskCompletionSource<bool>(
            TaskCreationOptions.RunContinuationsAsynchronously);

        connection.ConnectionShutdownAsync += (_, _) =>
        {
            interrupted.TrySetResult(true);
            return Task.CompletedTask;
        };

        channel.ChannelShutdownAsync += (_, _) =>
        {
            interrupted.TrySetResult(true);
            return Task.CompletedTask;
        };

        var consumer = new AsyncEventingBasicConsumer(channel);

        consumer.UnregisteredAsync += (_, _) =>
        {
            interrupted.TrySetResult(true);
            return Task.CompletedTask;
        };

        consumer.ReceivedAsync += async (_, delivery) =>
        {
            if (interrupted.Task.IsCompleted ||
                stoppingToken.IsCancellationRequested)
                return;

            using var activity = IntegrationTracing.Source.StartActivity(
                "carebridge.integration process",
                ActivityKind.Consumer,
                RabbitMqTraceContext.Extract(delivery.BasicProperties));

            activity?.SetTag("messaging.system", "rabbitmq");
            activity?.SetTag("messaging.destination.name", settings.Queue);
            activity?.SetTag("messaging.operation.type", "process");
            activity?.SetTag(
                "messaging.rabbitmq.destination.routing_key",
                delivery.RoutingKey);

            try
            {
                IncomingEventValidation(delivery);

                var incoming = parser.Parse(
                    delivery.BasicProperties,
                    delivery.Body);

                activity?.SetTag(
                    "messaging.message.id",
                    incoming.EventId.ToString());

                await using var scope =
                    scopeFactory.CreateAsyncScope();

                var processor = scope.ServiceProvider
                    .GetRequiredService<IIntegrationEventProcessor>();

                using var processingTimer =
                    IntegrationMetrics.ProcessingDuration.NewTimer();

                var result = await processor.ProcessAsync(
                    incoming, stoppingToken);

                activity?.SetTag(
                    "carebridge.processing.result",
                    result.ToString());

                if (result == IntegrationProcessingResult.Processed)
                {
                    IntegrationMetrics.ProcessedEvents.Inc();

                    await commitBarrier.AfterCommitAsync(
                        incoming.EventId, stoppingToken);
                }
                else if (result == IntegrationProcessingResult.Duplicate)
                {
                    IntegrationMetrics.DuplicateEvents.Inc();
                }

                await channel.BasicAckAsync(
                    delivery.DeliveryTag,
                    multiple: false,
                    cancellationToken: stoppingToken);

                activity?.SetTag(
                    "carebridge.delivery.action",
                    "ACKNOWLEDGE");

                activity?.SetStatus(ActivityStatusCode.Ok);

                Interlocked.Exchange(ref retryAttempts, 0);

                logger.LogInformation(
                    "Integration event {EventId}: {Result}",
                    incoming.EventId, result);
            }
            catch (InvalidEventException exception)
            {
                IntegrationMetrics.RejectedEvents.Inc();

                activity?.SetTag(
                    "error.type",
                    exception.GetType().Name);

                activity?.SetStatus(ActivityStatusCode.Error);

                try
                {
                    await channel.BasicRejectAsync(
                        delivery.DeliveryTag,
                        requeue: false,
                        cancellationToken: stoppingToken);

                    activity?.SetTag(
                        "carebridge.delivery.action",
                        "REJECT");

                    Interlocked.Exchange(ref retryAttempts, 0);

                    logger.LogWarning(
                        "Invalid integration event rejected to DLQ");
                }
                catch (Exception rejectException)
                {
                    activity?.SetTag(
                        "error.type",
                        rejectException.GetType().Name);

                    activity?.SetTag(
                        "carebridge.delivery.action",
                        "INTERRUPTED");

                    interrupted.TrySetResult(true);
                }
            }
            catch (Exception exception)
            {
                activity?.SetTag(
                    "error.type",
                    exception.GetType().Name);

                activity?.SetTag(
                    "carebridge.delivery.action",
                    "INTERRUPTED");

                activity?.SetStatus(ActivityStatusCode.Error);

                if (!stoppingToken.IsCancellationRequested)
                    IntegrationMetrics.ProcessingFailures.Inc();

                logger.LogWarning(
                    "Integration processing interrupted: {ErrorType}",
                    exception.GetType().Name);

                interrupted.TrySetResult(true);
            }
        };

        await channel.BasicConsumeAsync(
            queue: settings.Queue,
            autoAck: false,
            consumer: consumer,
            cancellationToken: stoppingToken);

        logger.LogInformation(
            "Integration consumer registered on {Queue}",
            settings.Queue);

        if (!connection.IsOpen || !channel.IsOpen)
            interrupted.TrySetResult(true);

        connectionState.SetConnected(true);

        try
        {
            await interrupted.Task.WaitAsync(stoppingToken);
        }
        finally
        {
            connectionState.SetConnected(false);
        }
    }

    private static void IncomingEventValidation(
        BasicDeliverEventArgs delivery)
    {
        if (delivery.RoutingKey != "appointment.created")
            throw new InvalidEventException(
                "Unsupported routing key");
    }
}

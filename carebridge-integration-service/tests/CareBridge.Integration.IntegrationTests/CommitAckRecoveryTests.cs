using CareBridge.Integration.Api.Monitoring;
using CareBridge.Integration.Application.Interfaces;
using CareBridge.Integration.Application.Services;
using System.Text;
using CareBridge.Integration.Api.Messaging;
using CareBridge.Integration.Infrastructure.Persistence;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.Extensions.DependencyInjection.Extensions;
using RabbitMQ.Client;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class CommitAckRecoveryTests
{
    [Fact]
    public async Task CommittedEvent_IsRedelivered_WithoutDuplicateRecord()
    {
        using var timeout =
            new CancellationTokenSource(TimeSpan.FromMinutes(3));

        var ct = timeout.Token;
        var eventId = Guid.NewGuid();
        var queue = $"carebridge.integration.test.{eventId:N}";
        var exchange = $"carebridge.integration.test.exchange.{eventId:N}";

        var password =
            TestEnvironment.RabbitMqPassword
            ?? throw new InvalidOperationException(
                "RabbitMQ password missing");

        var connectionString =
            Environment.GetEnvironmentVariable(
                "ConnectionStrings__IntegrationDb")
            ?? throw new InvalidOperationException(
                "Integration database configuration missing");

        var barrier = new ControlledCommitBarrier(eventId);
        var observer = new ProcessingObserver(eventId);

        var connectionFactory = new ConnectionFactory
        {
            HostName = TestEnvironment.RabbitMqHost,
            Port = TestEnvironment.RabbitMqPort,
            UserName = TestEnvironment.RabbitMqUsername,
            Password = password,
            AutomaticRecoveryEnabled = false
        };

        await using var connection =
            await connectionFactory.CreateConnectionAsync(ct);

        await using var channel =
            await connection.CreateChannelAsync(
                cancellationToken: ct);

        await channel.ExchangeDeclareAsync(
            exchange: exchange,
            type: ExchangeType.Direct,
            durable: false,
            autoDelete: false,
            arguments: null,
            cancellationToken: ct);

        await channel.QueueDeclareAsync(
            queue: queue,
            durable: false,
            exclusive: false,
            autoDelete: false,
            arguments: null,
            cancellationToken: ct);

        try
        {
            await using var factory =
                new WebApplicationFactory<Program>()
                    .WithWebHostBuilder(builder =>
                    {
                        builder.UseEnvironment("Testing");

                        builder.ConfigureAppConfiguration((_, config) =>
                        {
                            config.AddInMemoryCollection(
                                new Dictionary<string, string?>
                                {
                                    ["ConnectionStrings:IntegrationDb"] =
                                        connectionString,
                                    ["RabbitMq:Host"] = TestEnvironment.RabbitMqHost,
                                    ["RabbitMq:Port"] = TestEnvironment.RabbitMqPort.ToString(),
                                    ["RabbitMq:Username"] = TestEnvironment.RabbitMqUsername,
                                    ["RabbitMq:Password"] = password,
                                    ["RabbitMq:Queue"] = queue,
                                    ["RabbitMq:ConsumerEnabled"] = "true",
                                    ["RabbitMq:PrefetchCount"] = "1",
                                    ["RabbitMq:RetryInitialDelayMs"] = "1000",
                                    ["RabbitMq:RetryMaxDelayMs"] = "5000",
                                    ["RabbitMq:RetryJitter"] = "0"
                                });
                        });

                        builder.ConfigureServices(services =>
                        {
                            services.RemoveAll<IIntegrationEventProcessor>();
                            services.AddSingleton(observer);
                            services.AddScoped<IntegrationEventProcessor>();
                            services.AddScoped<IIntegrationEventProcessor,
                                ObservedIntegrationProcessor>();

                            services.RemoveAll<IIntegrationCommitBarrier>();

                            services.AddSingleton<IIntegrationCommitBarrier>(
                                barrier);
                        });
                    });

            using var client = factory.CreateClient();

            try
            {
                await channel.QueueBindAsync(
                    queue: queue,
                    exchange: exchange,
                    routingKey: "appointment.created",
                    cancellationToken: ct);

                var properties = new BasicProperties
                {
                    MessageId = eventId.ToString(),
                    Type = "AppointmentCreated",
                    ContentType = "application/json",
                    ContentEncoding = "UTF-8",
                    Persistent = true,
                    Headers = new Dictionary<string, object?>
                    {
                        ["event-version"] = 1
                    }
                };

                var payload = Encoding.UTF8.GetBytes(
                    """
                    {
                      "appointmentId": 930001,
                      "healthcareUnitId": 900001,
                      "appointmentTime": "2027-01-18T10:00:00",
                      "status": "SCHEDULED"
                    }
                    """);

                await channel.BasicPublishAsync(
                    exchange: exchange,
                    routingKey: "appointment.created",
                    mandatory: true,
                    basicProperties: properties,
                    body: payload,
                    cancellationToken: ct);

                await barrier.WaitForCommitAsync(ct);

                await using (var scope =
                    factory.Services.CreateAsyncScope())
                {
                    var db = scope.ServiceProvider
                        .GetRequiredService<IntegrationDbContext>();

                    var record = await db.IntegrationEvents
                        .AsNoTracking()
                        .SingleAsync(e => e.EventId == eventId, ct);

                    Assert.Equal("Processed", record.Status.ToString());
                    Assert.NotNull(record.TransformedPayload);
                }

                // Database commit succeeded, but ACK has not occurred.
                var duplicateBefore = IntegrationMetrics.DuplicateEvents.Value;
            var failuresBefore = IntegrationMetrics.ProcessingFailures.Value;

            Assert.True(IntegrationMetrics.ProcessedEvents.Value > 0);
            Assert.Equal(1d, IntegrationMetrics.ConsumerConnected.Value);

            barrier.ReleaseWithFailure();
            await observer.WaitForDuplicateAsync(ct);

            using var metricsTimeout =
                new CancellationTokenSource(TimeSpan.FromSeconds(10));

            while (
                IntegrationMetrics.DuplicateEvents.Value < duplicateBefore + 1 ||
                IntegrationMetrics.ProcessingFailures.Value < failuresBefore + 1)
            {
                await Task.Delay(100, metricsTimeout.Token);
            }

            Assert.True(
                IntegrationMetrics.DuplicateEvents.Value >= duplicateBefore + 1);

            Assert.True(
                IntegrationMetrics.ProcessingFailures.Value >= failuresBefore + 1);

                Assert.Equal(2, observer.Attempts);

                var recovered = false;

                for (var attempt = 0; attempt < 60; attempt++)
                {
                    var state = await channel.QueueDeclarePassiveAsync(
                        queue, ct);

                    if (state.MessageCount == 0 &&
                        state.ConsumerCount == 1)
                    {
                        // Cancel the consumer only after the observation
                        // period, then verify no unacknowledged message
                        // returns to the queue.
                        await Task.Delay(2000, ct);

                        recovered = true;
                        break;
                    }

                    await Task.Delay(1000, ct);
                }

                Assert.True(recovered,
                    "Consumer did not recover");
            }
            finally
            {
                barrier.ReleaseWithFailure();
            }

            await factory.DisposeAsync();

            var finalState = await channel.QueueDeclarePassiveAsync(
                queue, ct);

            Assert.Equal(0u, finalState.MessageCount);
            Assert.Equal(0u, finalState.ConsumerCount);

            var dbOptions =
                new DbContextOptionsBuilder<IntegrationDbContext>()
                    .UseNpgsql(connectionString)
                    .Options;

            await using var verificationDb =
                new IntegrationDbContext(dbOptions);

            Assert.Equal(1,
                await verificationDb.IntegrationEvents
                    .CountAsync(e => e.EventId == eventId, ct));
        }
        finally
        {
            await channel.ExchangeDeleteAsync(
                exchange: exchange,
                ifUnused: false,
                cancellationToken: CancellationToken.None);

            await channel.QueueDeleteAsync(
                queue: queue,
                ifUnused: false,
                ifEmpty: false,
                cancellationToken: CancellationToken.None);
        }
    }
}

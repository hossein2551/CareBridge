using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Services;
using CareBridge.Integration.Domain.Enums;
using CareBridge.Integration.Infrastructure.Persistence;
using Microsoft.EntityFrameworkCore;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class IntegrationConcurrencyTests
{
    [Theory]
    [InlineData(2)]
    [InlineData(5)]
    [InlineData(10)]
    public async Task ConcurrentProcessing_PersistsExactlyOneEvent(
        int concurrency)
    {
        var connectionString =
            Environment.GetEnvironmentVariable(
                "ConnectionStrings__IntegrationDb")
            ?? throw new InvalidOperationException(
                "Database configuration missing");

        var options =
            new DbContextOptionsBuilder<IntegrationDbContext>()
                .UseNpgsql(connectionString)
                .Options;

        var eventId = Guid.NewGuid();

        var incoming = new IncomingIntegrationEvent(
            eventId,
            "AppointmentCreated",
            "carebridge-api",
            1,
            """
            {
                "appointmentId":960001,
                "healthcareUnitId":1,
                "appointmentTime":"2027-01-15T10:00:00",
                "status":"SCHEDULED"
            }
            """);

        using var timeout =
            new CancellationTokenSource(TimeSpan.FromSeconds(60));

        var ct = timeout.Token;

        var start = new TaskCompletionSource<bool>(
            TaskCreationOptions.RunContinuationsAsynchronously);

        try
        {
            var tasks = Enumerable.Range(0, concurrency)
                .Select(async _ =>
                {
                    await using var db =
                        new IntegrationDbContext(options);

                    var repository =
                        new IntegrationEventRepository(db);

                    var processor = new IntegrationEventProcessor(
                        repository,
                        new AppointmentEventTransformer());

                    await start.Task.WaitAsync(ct);

                    return await processor.ProcessAsync(incoming, ct);
                })
                .ToArray();

            start.SetResult(true);

            var results = await Task.WhenAll(tasks);

            Assert.Equal(1, results.Count(result =>
                result == IntegrationProcessingResult.Processed));

            Assert.Equal(concurrency - 1, results.Count(result =>
                result == IntegrationProcessingResult.Duplicate));

            await using var verification =
                new IntegrationDbContext(options);

            var rows = await verification.IntegrationEvents
                .AsNoTracking()
                .Where(item => item.EventId == eventId)
                .ToListAsync(ct);

            var saved = Assert.Single(rows);

            Assert.Equal(IntegrationStatus.Processed, saved.Status);
            Assert.NotNull(saved.TransformedPayload);
            Assert.NotNull(saved.ProcessedAt);
        }
        finally
        {
            await using var cleanup =
                new IntegrationDbContext(options);

            await cleanup.IntegrationEvents
                .Where(item => item.EventId == eventId)
                .ExecuteDeleteAsync();
        }
    }
}

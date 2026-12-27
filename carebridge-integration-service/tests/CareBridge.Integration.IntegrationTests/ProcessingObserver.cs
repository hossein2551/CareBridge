using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Interfaces;
using CareBridge.Integration.Application.Services;

namespace CareBridge.Integration.IntegrationTests;

public sealed class ProcessingObserver(Guid targetEventId)
{
    private int attempts;

    private readonly TaskCompletionSource<bool> duplicate =
        new(TaskCreationOptions.RunContinuationsAsynchronously);

    public int Attempts => Volatile.Read(ref attempts);

    public void RecordAttempt(Guid eventId)
    {
        if (eventId == targetEventId)
            Interlocked.Increment(ref attempts);
    }

    public void RecordResult(
        Guid eventId,
        IntegrationProcessingResult result)
    {
        if (eventId == targetEventId &&
            result == IntegrationProcessingResult.Duplicate)
        {
            duplicate.TrySetResult(true);
        }
    }

    public Task WaitForDuplicateAsync(CancellationToken ct)
    {
        return duplicate.Task.WaitAsync(ct);
    }
}

public sealed class ObservedIntegrationProcessor(
    IntegrationEventProcessor processor,
    ProcessingObserver observer)
    : IIntegrationEventProcessor
{
    public async Task<IntegrationProcessingResult> ProcessAsync(
        IncomingIntegrationEvent incoming,
        CancellationToken cancellationToken = default)
    {
        observer.RecordAttempt(incoming.EventId);

        var result = await processor.ProcessAsync(
            incoming, cancellationToken);

        observer.RecordResult(incoming.EventId, result);

        return result;
    }
}

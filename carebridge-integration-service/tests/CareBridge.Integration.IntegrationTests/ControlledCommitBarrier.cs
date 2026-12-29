using CareBridge.Integration.Api.Messaging;

namespace CareBridge.Integration.IntegrationTests;

public sealed class ControlledCommitBarrier(Guid targetEventId)
    : IIntegrationCommitBarrier
{
    private int triggered;

    private readonly TaskCompletionSource<bool> committed =
        new(TaskCreationOptions.RunContinuationsAsynchronously);

    private readonly TaskCompletionSource<bool> released =
        new(TaskCreationOptions.RunContinuationsAsynchronously);

    public Task WaitForCommitAsync(CancellationToken cancellationToken)
    {
        return committed.Task.WaitAsync(cancellationToken);
    }

    public void ReleaseWithFailure()
    {
        released.TrySetResult(true);
    }

    public async Task AfterCommitAsync(
        Guid eventId,
        CancellationToken cancellationToken)
    {
        if (eventId != targetEventId ||
            Interlocked.Exchange(ref triggered, 1) != 0)
        {
            return;
        }

        committed.TrySetResult(true);

        await released.Task.WaitAsync(cancellationToken);

        throw new IOException(
            "Controlled failure after database commit and before ACK");
    }
}

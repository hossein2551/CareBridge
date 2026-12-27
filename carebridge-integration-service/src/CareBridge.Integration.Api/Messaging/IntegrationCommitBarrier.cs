namespace CareBridge.Integration.Api.Messaging;

public interface IIntegrationCommitBarrier
{
    Task AfterCommitAsync(
        Guid eventId,
        CancellationToken cancellationToken);
}

public sealed class NoOpIntegrationCommitBarrier
    : IIntegrationCommitBarrier
{
    public Task AfterCommitAsync(
        Guid eventId,
        CancellationToken cancellationToken)
    {
        return Task.CompletedTask;
    }
}

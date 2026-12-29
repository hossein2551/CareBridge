using CareBridge.Integration.Domain.Entities;

namespace CareBridge.Integration.Application.Interfaces;

public interface IIntegrationEventRepository
{
    Task<IntegrationEvent?> FindByEventIdAsync(
        Guid eventId,
        CancellationToken cancellationToken = default);

    Task<bool> TryAddAsync(
        IntegrationEvent integrationEvent,
        CancellationToken cancellationToken = default);
}

using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Domain.Enums;

namespace CareBridge.Integration.Application.Interfaces;

public interface IIntegrationEventReader
{
    Task<IntegrationEventPage> SearchAsync(
        int offset,
        int limit,
        IntegrationStatus? status,
        CancellationToken ct);

    Task<IntegrationEventResponse?> FindAsync(
        Guid eventId,
        CancellationToken ct);

    Task<IntegrationSummary> GetSummaryAsync(
        CancellationToken ct);
}

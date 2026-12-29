using CareBridge.Integration.Application.Contracts;

namespace CareBridge.Integration.Application.Interfaces;

public interface IIntegrationEventProcessor
{
    Task<IntegrationProcessingResult> ProcessAsync(
        IncomingIntegrationEvent integrationEvent,
        CancellationToken cancellationToken = default);
}

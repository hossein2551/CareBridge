using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Interfaces;
using CareBridge.Integration.Domain.Entities;

namespace CareBridge.Integration.Application.Services;

public sealed class IntegrationEventProcessor(
    IIntegrationEventRepository repository,
    IEventTransformer transformer)
    : IIntegrationEventProcessor
{
    public async Task<IntegrationProcessingResult> ProcessAsync(
        IncomingIntegrationEvent incoming,
        CancellationToken cancellationToken = default)
    {
        cancellationToken.ThrowIfCancellationRequested();

        var existing = await repository.FindByEventIdAsync(
            incoming.EventId,
            cancellationToken);

        if (existing is not null)
            return IntegrationProcessingResult.Duplicate;

        var integrationEvent = new IntegrationEvent(
            incoming.EventId,
            incoming.EventType,
            incoming.SourceService,
            incoming.Payload);

        var transformed = transformer.Transform(incoming);

        integrationEvent.MarkProcessed(transformed);

        var inserted = await repository.TryAddAsync(
            integrationEvent,
            cancellationToken);

        return inserted
            ? IntegrationProcessingResult.Processed
            : IntegrationProcessingResult.Duplicate;
    }
}

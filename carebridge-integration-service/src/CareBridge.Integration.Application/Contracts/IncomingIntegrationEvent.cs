namespace CareBridge.Integration.Application.Contracts;

public sealed record IncomingIntegrationEvent(
    Guid EventId,
    string EventType,
    string SourceService,
    int Version,
    string Payload);

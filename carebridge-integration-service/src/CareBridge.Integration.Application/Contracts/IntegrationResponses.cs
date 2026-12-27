namespace CareBridge.Integration.Application.Contracts;

public sealed record IntegrationEventResponse(
    Guid EventId,
    string EventType,
    string SourceService,
    string Status,
    DateTimeOffset ReceivedAt,
    DateTimeOffset? ProcessedAt);

public sealed record IntegrationEventPage(
    IReadOnlyList<IntegrationEventResponse> Items,
    int Offset,
    int Limit,
    int Total);

public sealed record IntegrationSummary(
    int Total,
    int Pending,
    int Processed,
    int Failed);

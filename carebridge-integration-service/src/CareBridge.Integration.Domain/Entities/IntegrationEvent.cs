using CareBridge.Integration.Domain.Enums;

namespace CareBridge.Integration.Domain.Entities;

public sealed class IntegrationEvent
{
    public Guid Id { get; private set; }
    public Guid EventId { get; private set; }
    public string EventType { get; private set; } = string.Empty;
    public string SourceService { get; private set; } = string.Empty;
    public string Payload { get; private set; } = string.Empty;
    public string? TransformedPayload { get; private set; }
    public IntegrationStatus Status { get; private set; }
    public DateTimeOffset ReceivedAt { get; private set; }
    public DateTimeOffset? ProcessedAt { get; private set; }
    public string? ErrorMessage { get; private set; }

    private IntegrationEvent() { }

    public IntegrationEvent(
        Guid eventId,
        string eventType,
        string sourceService,
        string payload)
    {
        if (eventId == Guid.Empty)
            throw new ArgumentException("Event ID is required.", nameof(eventId));

        ArgumentException.ThrowIfNullOrWhiteSpace(eventType);
        ArgumentException.ThrowIfNullOrWhiteSpace(sourceService);
        ArgumentException.ThrowIfNullOrWhiteSpace(payload);

        Id = Guid.NewGuid();
        EventId = eventId;
        EventType = eventType;
        SourceService = sourceService;
        Payload = payload;
        Status = IntegrationStatus.Pending;
        ReceivedAt = DateTimeOffset.UtcNow;
    }

    public void MarkProcessed(string transformedPayload)
    {
        if (Status != IntegrationStatus.Pending)
            throw new InvalidOperationException("Event is not pending.");

        ArgumentException.ThrowIfNullOrWhiteSpace(transformedPayload);

        TransformedPayload = transformedPayload;
        Status = IntegrationStatus.Processed;
        ProcessedAt = DateTimeOffset.UtcNow;
        ErrorMessage = null;
    }

    public void MarkFailed(string errorMessage)
    {
        if (Status != IntegrationStatus.Pending)
            throw new InvalidOperationException("Event is not pending.");

        ArgumentException.ThrowIfNullOrWhiteSpace(errorMessage);

        Status = IntegrationStatus.Failed;
        ErrorMessage = errorMessage;
    }
}

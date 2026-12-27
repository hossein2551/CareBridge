using System.Text.Json;
using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Interfaces;

namespace CareBridge.Integration.Application.Services;

public sealed class AppointmentEventTransformer : IEventTransformer
{
    public string Transform(IncomingIntegrationEvent incoming)
    {
        using var document = JsonDocument.Parse(incoming.Payload);
        var root = document.RootElement;

        return JsonSerializer.Serialize(new
        {
            schemaVersion = 1,
            eventId = incoming.EventId,
            eventType = incoming.EventType,
            sourceSystem = incoming.SourceService,
            resourceType = "Appointment",
            externalReference = root.GetProperty("appointmentId").GetInt64(),
            organizationReference = root.GetProperty("healthcareUnitId").GetInt64(),
            scheduledAt = root.GetProperty("appointmentTime").GetString(),
            status = "booked"
        });
    }
}

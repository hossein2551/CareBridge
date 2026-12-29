using System.Globalization;
using System.Text.Json;
using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Interfaces;

namespace CareBridge.Integration.Application.Services;

public sealed class AppointmentEventTransformer : IEventTransformer
{
    private const string Profile =
        "https://carebridge.example/fhir/StructureDefinition/carebridge-appointment";

    public string Transform(IncomingIntegrationEvent incoming)
    {
        using var document = JsonDocument.Parse(incoming.Payload);
        var root = document.RootElement;

        if (root.TryGetProperty("patientId", out var patient) &&
            root.TryGetProperty("appointmentStartUtc", out var start) &&
            root.TryGetProperty("appointmentEndUtc", out var end))
        {
            return JsonSerializer.Serialize(new
            {
                resourceType = "Appointment",
                id = FormatId(root.GetProperty("appointmentId")),
                meta = new
                {
                    profile = new[] { Profile }
                },
                status = "booked",
                start = start.GetString(),
                end = end.GetString(),
                participant = new[]
                {
                    new
                    {
                        actor = new
                        {
                            reference = "Patient/" + FormatId(patient)
                        },
                        status = "needs-action"
                    }
                },
                supportingInformation = new[]
                {
                    new
                    {
                        reference = "Organization/" +
                            FormatId(root.GetProperty("healthcareUnitId"))
                    }
                }
            });
        }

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

    private static string FormatId(JsonElement value) =>
        value.GetInt64().ToString(CultureInfo.InvariantCulture);
}
using System.Globalization;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;
using CareBridge.Integration.Application.Contracts;
using RabbitMQ.Client;

namespace CareBridge.Integration.Infrastructure.Messaging;

public sealed class AppointmentEventParser
{
    private const int MaxPayloadBytes = 16384;
    private const string EventType = "AppointmentCreated";

    private static readonly UTF8Encoding StrictUtf8 =
        new(false, true);

    public IncomingIntegrationEvent Parse(
        IReadOnlyBasicProperties properties,
        ReadOnlyMemory<byte> body)
    {
        if (properties is null)
            throw new InvalidEventException("Message properties are required");

        ValidateVersion(properties.Headers);

        if (!Guid.TryParseExact(properties.MessageId, "D", out var eventId)
            || eventId == Guid.Empty)
            throw new InvalidEventException("Invalid message ID");

        if (properties.Type != EventType)
            throw new InvalidEventException("Unsupported event type");

        if (!string.Equals(properties.ContentType,
                "application/json", StringComparison.OrdinalIgnoreCase))
            throw new InvalidEventException("Unsupported content type");

        if (!string.Equals(properties.ContentEncoding,
                "UTF-8", StringComparison.OrdinalIgnoreCase))
            throw new InvalidEventException("Unsupported content encoding");

        if (body.IsEmpty || body.Length > MaxPayloadBytes)
            throw new InvalidEventException("Invalid payload size");

        try
        {
            var payload = StrictUtf8.GetString(body.Span);

            using var document = JsonDocument.Parse(payload);
            var root = document.RootElement;

            if (root.ValueKind != JsonValueKind.Object)
                throw new InvalidEventException("Payload must be a JSON object");

            ValidateUniqueKeys(root);

            ValidatePositiveId(root, "appointmentId");
            ValidatePositiveId(root, "healthcareUnitId");

            if (!root.TryGetProperty("appointmentTime", out var time)
                || time.ValueKind != JsonValueKind.String
                || !IsValidLocalDateTime(time.GetString()))
                throw new InvalidEventException("Invalid appointment time");

            if (!root.TryGetProperty("status", out var status)
                || status.ValueKind != JsonValueKind.String
                || status.GetString() != "SCHEDULED")
                throw new InvalidEventException("Invalid appointment status");

            ValidateFhirFields(root);

            return new IncomingIntegrationEvent(
                eventId,
                EventType,
                "carebridge-api",
                1,
                payload);
        }
        catch (JsonException)
        {
            throw new InvalidEventException("Invalid event JSON");
        }
        catch (DecoderFallbackException)
        {
            throw new InvalidEventException("Invalid UTF-8 payload");
        }
    }

    private static void ValidateFhirFields(JsonElement root)
    {
        bool hasPatient = root.TryGetProperty("patientId", out _);
        bool hasStart = root.TryGetProperty("appointmentStartUtc", out var start);
        bool hasEnd = root.TryGetProperty("appointmentEndUtc", out var end);

        if (!hasPatient && !hasStart && !hasEnd)
            return;

        if (!hasPatient || !hasStart || !hasEnd)
            throw new InvalidEventException("Incomplete FHIR event fields");

        ValidatePositiveId(root, "patientId");

        var startUtc = ParseUtcInstant(start);
        var endUtc = ParseUtcInstant(end);

        if (string.CompareOrdinal(endUtc, startUtc) <= 0)
            throw new InvalidEventException("Invalid appointment time range");
    }

    private static string ParseUtcInstant(JsonElement element)
    {
        if (element.ValueKind != JsonValueKind.String)
            throw new InvalidEventException("Invalid UTC appointment time");

        var value = element.GetString()!;

        var match = Regex.Match(value,
            @"\A([0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2})(?:\.([0-9]{1,9}))?Z\z");

        if (!match.Success ||
            !DateTime.TryParseExact(
                match.Groups[1].Value,
                "yyyy-MM-dd'T'HH:mm:ss",
                CultureInfo.InvariantCulture,
                DateTimeStyles.None,
                out _))
            throw new InvalidEventException("Invalid UTC appointment time");

        return match.Groups[1].Value + "." +
            match.Groups[2].Value.PadRight(9, '0') + "Z";
    }

    private static void ValidateVersion(
        IDictionary<string, object?>? headers)
    {
        if (headers is null ||
            !headers.TryGetValue("event-version", out var version))
            return;

        long value = version switch
        {
            sbyte v => v,
            byte v => v,
            short v => v,
            int v => v,
            long v => v,
            _ => throw new InvalidEventException("Invalid event version")
        };

        if (value != 1)
            throw new InvalidEventException("Unsupported event version");
    }

    private static void ValidatePositiveId(
        JsonElement root, string name)
    {
        if (!root.TryGetProperty(name, out var value)
            || value.ValueKind != JsonValueKind.Number
            || !value.TryGetInt64(out var id)
            || id <= 0)
            throw new InvalidEventException($"Invalid field: {name}");
    }

    private static bool IsValidLocalDateTime(string? value)
    {
        if (value is null)
            return false;

        var match = Regex.Match(value,
            @"^(\d{4}-\d{2}-\d{2}T\d{2}:\d{2})(?::(\d{2})(?:\.(\d{1,9}))?)?$");

        if (!match.Success)
            return false;

        var normalized = match.Groups[1].Value + ":" +
            (match.Groups[2].Success ? match.Groups[2].Value : "00");

        return DateTime.TryParseExact(
            normalized,
            "yyyy-MM-dd'T'HH:mm:ss",
            CultureInfo.InvariantCulture,
            DateTimeStyles.None,
            out _);
    }

    private static void ValidateUniqueKeys(JsonElement element)
    {
        if (element.ValueKind == JsonValueKind.Object)
        {
            var names = new HashSet<string>(StringComparer.Ordinal);

            foreach (var property in element.EnumerateObject())
            {
                if (!names.Add(property.Name))
                    throw new InvalidEventException("Duplicate JSON key");

                ValidateUniqueKeys(property.Value);
            }
        }
        else if (element.ValueKind == JsonValueKind.Array)
        {
            foreach (var item in element.EnumerateArray())
                ValidateUniqueKeys(item);
        }
    }
}

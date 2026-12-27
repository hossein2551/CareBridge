using System.Text.Json;
using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Services;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class FhirTransformationTests
{
    private readonly AppointmentEventTransformer transformer = new();

    private const string LegacyPayload = """
        {
            "appointmentId":123,
            "healthcareUnitId":45,
            "appointmentTime":"2027-01-15T10:00:00",
            "status":"SCHEDULED"
        }
        """;

    private const string ExtendedPayload = """
        {
            "appointmentId":123,
            "healthcareUnitId":45,
            "appointmentTime":"2027-01-15T10:00:00",
            "status":"SCHEDULED",
            "patientId":12,
            "appointmentStartUtc":"2027-01-15T09:00:00Z",
            "appointmentEndUtc":"2027-01-15T09:30:00Z"
        }
        """;

    private JsonElement Transform(string payload)
    {
        var incoming = new IncomingIntegrationEvent(
            Guid.NewGuid(),
            "AppointmentCreated",
            "carebridge-api",
            1,
            payload);

        using var document = JsonDocument.Parse(
            transformer.Transform(incoming));

        return document.RootElement.Clone();
    }

    [Fact]
    public void ProducesFhirAppointment()
    {
        var resource = Transform(ExtendedPayload);

        Assert.Equal("Appointment",
            resource.GetProperty("resourceType").GetString());

        Assert.Equal("123",
            resource.GetProperty("id").GetString());

        Assert.Equal("booked",
            resource.GetProperty("status").GetString());
    }

    [Fact]
    public void DeclaresCareBridgeProfile()
    {
        var resource = Transform(ExtendedPayload);

        Assert.Equal(
            "https://carebridge.example/fhir/StructureDefinition/carebridge-appointment",
            resource.GetProperty("meta")
                .GetProperty("profile")[0].GetString());
    }

    [Fact]
    public void PreservesUtcTimes()
    {
        var resource = Transform(ExtendedPayload);

        Assert.Equal("2027-01-15T09:00:00Z",
            resource.GetProperty("start").GetString());

        Assert.Equal("2027-01-15T09:30:00Z",
            resource.GetProperty("end").GetString());
    }

    [Fact]
    public void MapsPatientReference()
    {
        var participant = Transform(ExtendedPayload)
            .GetProperty("participant")[0];

        Assert.Equal("Patient/12",
            participant.GetProperty("actor")
                .GetProperty("reference").GetString());

        Assert.Equal("needs-action",
            participant.GetProperty("status").GetString());
    }

    [Fact]
    public void MapsOrganizationReference()
    {
        var resource = Transform(ExtendedPayload);

        Assert.Equal("Organization/45",
            resource.GetProperty("supportingInformation")[0]
                .GetProperty("reference").GetString());
    }

    [Fact]
    public void ExcludesLegacyEnvelopeFromFhirResource()
    {
        var resource = Transform(ExtendedPayload);

        foreach (var field in new[]
        {
            "schemaVersion", "eventId", "eventType",
            "sourceSystem", "externalReference",
            "organizationReference", "scheduledAt"
        })
        {
            Assert.False(resource.TryGetProperty(field, out _));
        }
    }

    [Fact]
    public void PreservesLegacyTransformation()
    {
        var resource = Transform(LegacyPayload);

        Assert.Equal(1,
            resource.GetProperty("schemaVersion").GetInt32());

        Assert.Equal(123L,
            resource.GetProperty("externalReference").GetInt64());

        Assert.Equal(45L,
            resource.GetProperty("organizationReference").GetInt64());

        Assert.Equal("2027-01-15T10:00:00",
            resource.GetProperty("scheduledAt").GetString());

        Assert.False(resource.TryGetProperty("meta", out _));
    }

    [Fact]
    public void PreservesFractionalSecondPrecision()
    {
        var payload = ExtendedPayload.Replace(
            "09:00:00Z", "09:00:00.123456789Z");

        Assert.Equal("2027-01-15T09:00:00.123456789Z",
            Transform(payload).GetProperty("start").GetString());
    }
}
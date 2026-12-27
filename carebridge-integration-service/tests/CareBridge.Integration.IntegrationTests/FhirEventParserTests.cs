using System.Text;
using CareBridge.Integration.Infrastructure.Messaging;
using RabbitMQ.Client;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class FhirEventParserTests
{
    private readonly AppointmentEventParser parser = new();

    private const string BasePayload =
        "{\"appointmentId\":123,\"healthcareUnitId\":45," +
        "\"appointmentTime\":\"2027-01-15T10:00:00\"," +
        "\"status\":\"SCHEDULED\"";

    private const string ValidFields =
        ",\"patientId\":12," +
        "\"appointmentStartUtc\":\"2027-01-15T09:00:00Z\"," +
        "\"appointmentEndUtc\":\"2027-01-15T09:30:00Z\"";

    private static BasicProperties Properties() => new()
    {
        MessageId = Guid.NewGuid().ToString(),
        Type = "AppointmentCreated",
        ContentType = "application/json",
        ContentEncoding = "UTF-8",
        Headers = new Dictionary<string, object?>
        {
            ["event-version"] = 1
        }
    };

    [Fact]
    public void AcceptsExtendedEvent()
    {
        var payload = BasePayload + ValidFields + "}";

        var result = parser.Parse(
            Properties(), Encoding.UTF8.GetBytes(payload));

        Assert.Equal(payload, result.Payload);
    }

    [Fact]
    public void AcceptsLegacyEvent()
    {
        var payload = BasePayload + "}";

        Assert.Equal(payload, parser.Parse(
            Properties(), Encoding.UTF8.GetBytes(payload)).Payload);
    }

    [Theory]
    [InlineData(",\"patientId\":12")]
    [InlineData(",\"appointmentStartUtc\":\"2027-01-15T09:00:00Z\"")]
    [InlineData(",\"appointmentEndUtc\":\"2027-01-15T09:30:00Z\"")]
    public void RejectsIncompleteFields(string fields)
    {
        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(Properties(),
                Encoding.UTF8.GetBytes(BasePayload + fields + "}")));
    }

    [Theory]
    [InlineData("\"patientId\":12", "\"patientId\":0")]
    [InlineData("\"patientId\":12", "\"patientId\":-1")]
    [InlineData("\"patientId\":12", "\"patientId\":\"12\"")]
    [InlineData("\"patientId\":12", "\"patientId\":null")]
    [InlineData("09:30:00Z", "08:30:00Z")]
    [InlineData("09:30:00Z", "09:00:00Z")]
    [InlineData("09:30:00Z", "09:30:00")]
    [InlineData("09:30:00Z", "09:30:00+01:00")]
    [InlineData("09:30:00Z", "25:30:00Z")]
    [InlineData("2027-01-15T09:30", "2027-02-30T09:30")]
    public void RejectsInvalidFields(string original, string replacement)
    {
        var payload = BasePayload +
            ValidFields.Replace(original, replacement) + "}";

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(Properties(), Encoding.UTF8.GetBytes(payload)));
    }

    [Fact]
    public void PreservesNanosecondPrecision()
    {
        var fields = ValidFields
            .Replace("09:00:00Z", "09:00:00.000000001Z")
            .Replace("09:30:00Z", "09:00:00.000000002Z");

        var payload = BasePayload + fields + "}";

        Assert.Equal(payload, parser.Parse(
            Properties(), Encoding.UTF8.GetBytes(payload)).Payload);
    }
}
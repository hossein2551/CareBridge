using System.Text;
using CareBridge.Integration.Infrastructure.Messaging;
using RabbitMQ.Client;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class AppointmentEventParserTests
{
    private readonly AppointmentEventParser parser = new();

    private const string ValidPayload = """
        {
            "appointmentId":123,
            "healthcareUnitId":45,
            "appointmentTime":"2027-01-15T10:00:00",
            "status":"SCHEDULED"
        }
        """;

    private static BasicProperties CreateProperties() => new()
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
    public void Parse_ValidEvent_PreservesContract()
    {
        var properties = CreateProperties();

        var result = parser.Parse(
            properties, Encoding.UTF8.GetBytes(ValidPayload));

        Assert.Equal(Guid.Parse(properties.MessageId!), result.EventId);
        Assert.Equal("AppointmentCreated", result.EventType);
        Assert.Equal("carebridge-api", result.SourceService);
        Assert.Equal(1, result.Version);
        Assert.Equal(ValidPayload, result.Payload);
    }

    [Fact]
    public void Parse_LegacyEvent_AcceptsMissingVersion()
    {
        var properties = CreateProperties();
        properties.Headers = null;

        var result = parser.Parse(
            properties, Encoding.UTF8.GetBytes(ValidPayload));

        Assert.Equal(1, result.Version);
    }

    [Theory]
    [InlineData(0)]
    [InlineData(2)]
    [InlineData(-1)]
    public void Parse_RejectsUnsupportedVersion(int version)
    {
        var properties = CreateProperties();
        properties.Headers!["event-version"] = version;

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                properties, Encoding.UTF8.GetBytes(ValidPayload)));
    }

    [Fact]
    public void Parse_RejectsStringVersion()
    {
        var properties = CreateProperties();
        properties.Headers!["event-version"] = "1";

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                properties, Encoding.UTF8.GetBytes(ValidPayload)));
    }

    [Theory]
    [InlineData("")]
    [InlineData("invalid")]
    [InlineData("00000000-0000-0000-0000-000000000000")]
    public void Parse_RejectsInvalidMessageId(string id)
    {
        var properties = CreateProperties();
        properties.MessageId = id;

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                properties, Encoding.UTF8.GetBytes(ValidPayload)));
    }

    [Fact]
    public void Parse_RejectsUnsupportedEventType()
    {
        var properties = CreateProperties();
        properties.Type = "UnknownEvent";

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                properties, Encoding.UTF8.GetBytes(ValidPayload)));
    }

    [Fact]
    public void Parse_RejectsIncorrectContentType()
    {
        var properties = CreateProperties();
        properties.ContentType = "text/plain";

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                properties, Encoding.UTF8.GetBytes(ValidPayload)));
    }

    [Fact]
    public void Parse_RejectsIncorrectEncoding()
    {
        var properties = CreateProperties();
        properties.ContentEncoding = "ASCII";

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                properties, Encoding.UTF8.GetBytes(ValidPayload)));
    }

    [Theory]
    [InlineData("")]
    [InlineData("{")]
    [InlineData("[]")]
    [InlineData("null")]
    [InlineData("{}")]
    public void Parse_RejectsInvalidPayload(string payload)
    {
        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                CreateProperties(), Encoding.UTF8.GetBytes(payload)));
    }

    [Theory]
    [InlineData("123", "0")]
    [InlineData("123", "-1")]
    [InlineData("123", "1.5")]
    [InlineData("123", "\"123\"")]
    [InlineData("SCHEDULED", "CANCELLED")]
    [InlineData("2027-01-15T10:00:00", "invalid")]
    public void Parse_RejectsInvalidField(
        string original, string replacement)
    {
        var payload = ValidPayload.Replace(original, replacement);

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                CreateProperties(), Encoding.UTF8.GetBytes(payload)));
    }

    [Fact]
    public void Parse_RejectsDuplicateJsonKeys()
    {
        var payload = ValidPayload.Replace(
            "\"appointmentId\":123",
            "\"appointmentId\":123,\"appointmentId\":456");

        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                CreateProperties(), Encoding.UTF8.GetBytes(payload)));
    }

    [Fact]
    public void Parse_RejectsTrailingJson()
    {
        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                CreateProperties(),
                Encoding.UTF8.GetBytes(ValidPayload + "{}")));
    }

    [Fact]
    public void Parse_RejectsInvalidUtf8()
    {
        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                CreateProperties(),
                new byte[] { 0xFF, 0xFE }));
    }

    [Fact]
    public void Parse_RejectsOversizedPayload()
    {
        Assert.Throws<InvalidEventException>(() =>
            parser.Parse(
                CreateProperties(), new byte[16385]));
    }

    [Fact]
    public void Parse_AcceptsUnknownFutureFields()
    {
        var payload = ValidPayload.Replace(
            "\"status\":\"SCHEDULED\"",
            "\"status\":\"SCHEDULED\",\"futureField\":{\"value\":1}");

        var result = parser.Parse(
            CreateProperties(), Encoding.UTF8.GetBytes(payload));

        Assert.Equal(payload, result.Payload);
    }
}

using System.Text.Json.Nodes;
using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Application.Services;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class FhirSharedContractTests
{
    private static string FindContract()
    {
        return Path.Combine(
            AppContext.BaseDirectory,
            "Contracts",
            "appointment-transformation-v1.json");
    }

    [Fact]
    public void TransformationMatchesSharedContract()
    {
        var fixture = JsonNode.Parse(
            File.ReadAllText(FindContract()))!;

        var incoming = new IncomingIntegrationEvent(
            Guid.NewGuid(),
            "AppointmentCreated",
            "carebridge-api",
            1,
            fixture["event"]!.ToJsonString());

        var transformer = new AppointmentEventTransformer();

        var actual = JsonNode.Parse(
            transformer.Transform(incoming));

        var expected = fixture["expectedResource"];

        Assert.True(
            JsonNode.DeepEquals(expected, actual),
            "C# transformation differs from shared FHIR contract");
    }
}
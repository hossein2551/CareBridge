using System.Net;
using System.Text.Json;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Extensions.Configuration;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class IntegrationOpenApiTests
{
    private static WebApplicationFactory<Program> CreateFactory(
        string environment)
    {
        var connectionString =
            Environment.GetEnvironmentVariable(
                "ConnectionStrings__IntegrationDb")
            ?? throw new InvalidOperationException(
                "Integration database configuration missing");

        return new WebApplicationFactory<Program>()
            .WithWebHostBuilder(builder =>
            {
                builder.UseEnvironment(environment);

                builder.ConfigureAppConfiguration((_, config) =>
                {
                    config.AddInMemoryCollection(
                        new Dictionary<string, string?>
                        {
                            ["ConnectionStrings:IntegrationDb"] =
                                connectionString,
                            ["RabbitMq:ConsumerEnabled"] = "false",
                            ["Keycloak:Authority"] =
                                "https://keycloak.test/realms/carebridge",
                            ["Keycloak:Audience"] =
                                "carebridge-integration-service",
                            ["Keycloak:RequireHttpsMetadata"] = "true"
                        });
                });
            });
    }

    [Fact]
    public async Task Development_ExposesValidOpenApiDocument()
    {
        await using var factory = CreateFactory("Development");
        using var client = factory.CreateClient();

        var response = await client.GetAsync("/openapi/v1.json");

        Assert.Equal(HttpStatusCode.OK, response.StatusCode);

        using var document = JsonDocument.Parse(
            await response.Content.ReadAsStringAsync());

        var root = document.RootElement;

        Assert.StartsWith(
            "3.",
            root.GetProperty("openapi").GetString());

        Assert.True(root.TryGetProperty("info", out _));
        Assert.True(root.TryGetProperty("paths", out _));
    }

    [Theory]
    [InlineData("/api/integrations")]
    [InlineData("/api/integrations/{eventId}")]
    [InlineData("/api/integrations/summary")]
    public async Task OpenApi_ContainsReadOperations(string path)
    {
        await using var factory = CreateFactory("Development");
        using var client = factory.CreateClient();

        using var document = JsonDocument.Parse(
            await client.GetStringAsync("/openapi/v1.json"));

        var operation = document.RootElement
            .GetProperty("paths")
            .GetProperty(path)
            .GetProperty("get");

        Assert.True(operation
            .GetProperty("responses")
            .TryGetProperty("200", out _));
    }

    [Fact]
    public async Task OpenApi_ContainsPaginationAndStatusParameters()
    {
        await using var factory = CreateFactory("Development");
        using var client = factory.CreateClient();

        using var document = JsonDocument.Parse(
            await client.GetStringAsync("/openapi/v1.json"));

        var parameters = document.RootElement
            .GetProperty("paths")
            .GetProperty("/api/integrations")
            .GetProperty("get")
            .GetProperty("parameters")
            .EnumerateArray()
            .Select(p => p.GetProperty("name").GetString())
            .ToArray();

        Assert.Contains("offset", parameters);
        Assert.Contains("limit", parameters);
        Assert.Contains("status", parameters);
    }

    [Fact]
    public async Task OpenApi_DocumentsErrorResponses()
    {
        await using var factory = CreateFactory("Development");
        using var client = factory.CreateClient();

        using var document = JsonDocument.Parse(
            await client.GetStringAsync("/openapi/v1.json"));

        var paths = document.RootElement.GetProperty("paths");

        Assert.True(paths
            .GetProperty("/api/integrations")
            .GetProperty("get")
            .GetProperty("responses")
            .TryGetProperty("400", out _));

        Assert.True(paths
            .GetProperty("/api/integrations/{eventId}")
            .GetProperty("get")
            .GetProperty("responses")
            .TryGetProperty("404", out _));
    }

    [Fact]
    public async Task Production_DoesNotExposeOpenApi()
    {
        await using var factory = CreateFactory("Production");
        using var client = factory.CreateClient();

        var response = await client.GetAsync("/openapi/v1.json");

        Assert.Contains(response.StatusCode, new[] {
            HttpStatusCode.NotFound,
            HttpStatusCode.Unauthorized
        });
    }

    [Fact]
    public void Production_OpenApiRouteIsNotRegistered()
    {
        using var factory = CreateFactory("Production");
        using var client = factory.CreateClient();

        var source = Microsoft.Extensions.DependencyInjection
            .ServiceProviderServiceExtensions
            .GetRequiredService<
                Microsoft.AspNetCore.Routing.EndpointDataSource>(
                    factory.Services);

        Assert.DoesNotContain(
            source.Endpoints
                .OfType<Microsoft.AspNetCore.Routing.RouteEndpoint>(),
            endpoint => endpoint.RoutePattern.RawText?
                .Contains("openapi",
                    StringComparison.OrdinalIgnoreCase) == true);
    }

    [Fact]
    public async Task OpenApi_DocumentsBearerSecurity()
    {
        await using var factory = CreateFactory("Development");
        using var client = factory.CreateClient();

        using var document = JsonDocument.Parse(
            await client.GetStringAsync("/openapi/v1.json"));

        var root = document.RootElement;

        var bearer = root.GetProperty("components")
            .GetProperty("securitySchemes")
            .GetProperty("Bearer");

        Assert.Equal("http",
            bearer.GetProperty("type").GetString());

        Assert.Equal("bearer",
            bearer.GetProperty("scheme").GetString());

        Assert.Equal("JWT",
            bearer.GetProperty("bearerFormat").GetString());
    }

    [Theory]
    [InlineData("/api/integrations")]
    [InlineData("/api/integrations/{eventId}")]
    [InlineData("/api/integrations/summary")]
    public async Task OpenApi_DocumentsProtectedOperations(
        string path)
    {
        await using var factory = CreateFactory("Development");
        using var client = factory.CreateClient();

        using var document = JsonDocument.Parse(
            await client.GetStringAsync("/openapi/v1.json"));

        var operation = document.RootElement
            .GetProperty("paths")
            .GetProperty(path)
            .GetProperty("get");

        Assert.Contains(
            operation.GetProperty("security").EnumerateArray(),
            requirement =>
                requirement.TryGetProperty("Bearer", out _));

        var responses = operation.GetProperty("responses");

        Assert.True(responses.TryGetProperty("401", out _));
        Assert.True(responses.TryGetProperty("403", out _));
    }
}

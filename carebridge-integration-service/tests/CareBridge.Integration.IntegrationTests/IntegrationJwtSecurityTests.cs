using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Extensions.Configuration;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class IntegrationJwtSecurityTests
{
    private static WebApplicationFactory<Program> CreateFactory()
    {
        var connectionString =
            Environment.GetEnvironmentVariable(
                "ConnectionStrings__IntegrationDb")
            ?? throw new InvalidOperationException(
                "Integration database configuration missing");

        return new WebApplicationFactory<Program>()
            .WithWebHostBuilder(builder =>
            {
                builder.UseEnvironment("Testing");

                builder.ConfigureAppConfiguration((_, config) =>
                {
                    config.AddInMemoryCollection(
                        new Dictionary<string, string?>
                        {
                            ["ConnectionStrings:IntegrationDb"] =
                                connectionString,
                            ["RabbitMq:ConsumerEnabled"] = "false",
                            ["Keycloak:Authority"] =
                                TestEnvironment.KeycloakAuthority,
                            ["Keycloak:Audience"] =
                                "carebridge-integration-service",
                            ["Keycloak:RequireHttpsMetadata"] = "false"
                        });
                });
            });
    }

    private static async Task<string> GetAdminTokenAsync()
    {
        var secret = TestEnvironment.KeycloakClientSecret
            ?? throw new InvalidOperationException(
                "E2E client secret missing");

        using var client = new HttpClient();

        using var response = await client.PostAsync(
            (TestEnvironment.KeycloakAuthority + "/protocol/openid-connect/token"),
            new FormUrlEncodedContent(
                new Dictionary<string, string>
                {
                    ["grant_type"] = "client_credentials",
                    ["client_id"] = "carebridge-e2e",
                    ["client_secret"] = secret
                }));

        response.EnsureSuccessStatusCode();

        using var document = JsonDocument.Parse(
            await response.Content.ReadAsStringAsync());

        return document.RootElement
            .GetProperty("access_token")
            .GetString()!;
    }

    [Theory]
    [InlineData("/api/integrations")]
    [InlineData("/api/integrations/summary")]
    [InlineData("/api/integrations/00000000-0000-0000-0000-000000000001")]
    public async Task AnonymousRequest_ReturnsUnauthorized(
        string path)
    {
        await using var factory = CreateFactory();
        using var client = factory.CreateClient();

        var response = await client.GetAsync(path);

        Assert.Equal(
            HttpStatusCode.Unauthorized,
            response.StatusCode);
    }

    [Theory]
    [InlineData("/api/integrations")]
    [InlineData("/api/integrations/summary")]
    public async Task RealAdminToken_GrantsAccess(string path)
    {
        await using var factory = CreateFactory();
        using var client = factory.CreateClient();

        var token = await GetAdminTokenAsync();

        client.DefaultRequestHeaders.Authorization =
            new AuthenticationHeaderValue("Bearer", token);

        var response = await client.GetAsync(path);

        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
    }

    [Fact]
    public async Task InvalidToken_ReturnsUnauthorized()
    {
        await using var factory = CreateFactory();
        using var client = factory.CreateClient();

        client.DefaultRequestHeaders.Authorization =
            new AuthenticationHeaderValue(
                "Bearer", "invalid.jwt.token");

        var response = await client.GetAsync(
            "/api/integrations");

        Assert.Equal(
            HttpStatusCode.Unauthorized,
            response.StatusCode);
    }

    [Fact]
    public async Task TamperedSignature_ReturnsUnauthorized()
    {
        await using var factory = CreateFactory();
        using var client = factory.CreateClient();

        var token = await GetAdminTokenAsync();
        var segments = token.Split('.');

        Assert.Equal(3, segments.Length);
        Assert.NotEmpty(segments[2]);

        var replacement =
            segments[2][0] == 'A' ? 'B' : 'A';

        segments[2] =
            replacement + segments[2][1..];

        client.DefaultRequestHeaders.Authorization =
            new AuthenticationHeaderValue(
                "Bearer", string.Join(".", segments));

        var response = await client.GetAsync(
            "/api/integrations");

        Assert.Equal(
            HttpStatusCode.Unauthorized,
            response.StatusCode);
    }

    [Fact]
    public async Task Liveness_RemainsPublic()
    {
        await using var factory = CreateFactory();
        using var client = factory.CreateClient();

        var response = await client.GetAsync(
            "/health/live");

        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
    }
}

using System.Net;
using CareBridge.Integration.Api.Health;
using CareBridge.Integration.Infrastructure.Messaging;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.Diagnostics.HealthChecks;
using Microsoft.Extensions.Options;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class IntegrationHealthTests
{
    private static WebApplicationFactory<Program> CreateFactory(
        bool databaseAvailable)
    {
        var connectionString =
            Environment.GetEnvironmentVariable(
                "ConnectionStrings__IntegrationDb")
            ?? throw new InvalidOperationException(
                "Integration database configuration missing");

        if (!databaseAvailable)
        {
            connectionString =
                "Host=127.0.0.1;Port=1;Database=unavailable;" +
                "Username=unavailable;Password=unavailable;" +
                "Timeout=2;Command Timeout=2;Pooling=false";
        }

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
                                "https://keycloak.test/realms/carebridge",
                            ["Keycloak:Audience"] =
                                "carebridge-integration-service",
                            ["Keycloak:RequireHttpsMetadata"] = "true"
                        });
                });
            });
    }

    [Fact]
    public async Task HealthyDatabase_ReadinessReturns200()
    {
        await using var factory = CreateFactory(true);
        using var client = factory.CreateClient();

        using var response = await client.GetAsync(
            "/health/ready");

        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
    }

    [Fact]
    public async Task UnavailableDatabase_ReadinessReturns503()
    {
        await using var factory = CreateFactory(false);
        using var client = factory.CreateClient();

        using var response = await client.GetAsync(
            "/health/ready");

        Assert.Equal(
            HttpStatusCode.ServiceUnavailable,
            response.StatusCode);
    }

    [Theory]
    [InlineData(true)]
    [InlineData(false)]
    public async Task Liveness_IsIndependentOfDatabase(
        bool databaseAvailable)
    {
        await using var factory =
            CreateFactory(databaseAvailable);

        using var client = factory.CreateClient();

        using var response = await client.GetAsync(
            "/health/live");

        Assert.Equal(HttpStatusCode.OK, response.StatusCode);
    }

    [Theory]
    [InlineData(false, false, HealthStatus.Healthy)]
    [InlineData(true, false, HealthStatus.Unhealthy)]
    [InlineData(true, true, HealthStatus.Healthy)]
    public async Task RabbitMqHealth_ReflectsConsumerState(
        bool enabled,
        bool connected,
        HealthStatus expected)
    {
        var state = new ConsumerConnectionState();
        state.SetConnected(connected);

        var options = Options.Create(new RabbitMqOptions
        {
            ConsumerEnabled = enabled
        });

        var check = new RabbitMqHealthCheck(state, options);

        var result = await check.CheckHealthAsync(
            new HealthCheckContext());

        Assert.Equal(expected, result.Status);
    }

    [Fact]
    public async Task RabbitMqHealth_ReflectsRecovery()
    {
        var state = new ConsumerConnectionState();

        var check = new RabbitMqHealthCheck(
            state,
            Options.Create(new RabbitMqOptions
            {
                ConsumerEnabled = true
            }));

        var context = new HealthCheckContext();

        state.SetConnected(true);

        Assert.Equal(
            HealthStatus.Healthy,
            (await check.CheckHealthAsync(context)).Status);

        state.SetConnected(false);

        Assert.Equal(
            HealthStatus.Unhealthy,
            (await check.CheckHealthAsync(context)).Status);

        state.SetConnected(true);

        Assert.Equal(
            HealthStatus.Healthy,
            (await check.CheckHealthAsync(context)).Status);
    }
}

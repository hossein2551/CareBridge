using System.Net;
using System.Net.Http.Json;
using System.Net.Http.Headers;
using System.Text.Json;
using CareBridge.Integration.Application.Contracts;
using CareBridge.Integration.Domain.Entities;
using CareBridge.Integration.Infrastructure.Persistence;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.EntityFrameworkCore;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class IntegrationRestApiTests : IAsyncLifetime
{
    private readonly Guid eventId = Guid.NewGuid();
    private readonly Guid pendingId = Guid.NewGuid();

    private WebApplicationFactory<Program> factory = null!;
    private HttpClient client = null!;

    public async Task InitializeAsync()
    {
        var connectionString =
            Environment.GetEnvironmentVariable(
                "ConnectionStrings__IntegrationDb")
            ?? throw new InvalidOperationException(
                "Integration database configuration missing");

        factory = new WebApplicationFactory<Program>()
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

        client = factory.CreateClient();

        var secret = TestEnvironment.KeycloakClientSecret
            ?? throw new InvalidOperationException(
                "E2E client secret missing");

        using var tokenClient = new HttpClient();

        using var tokenResponse = await tokenClient.PostAsync(
            (TestEnvironment.KeycloakAuthority + "/protocol/openid-connect/token"),
            new FormUrlEncodedContent(
                new Dictionary<string, string>
                {
                    ["grant_type"] = "client_credentials",
                    ["client_id"] = "carebridge-e2e",
                    ["client_secret"] = secret
                }));

        tokenResponse.EnsureSuccessStatusCode();

        using var tokenDocument = JsonDocument.Parse(
            await tokenResponse.Content.ReadAsStringAsync());

        client.DefaultRequestHeaders.Authorization =
            new AuthenticationHeaderValue(
                "Bearer",
                tokenDocument.RootElement
                    .GetProperty("access_token")
                    .GetString());

        await using var scope =
            factory.Services.CreateAsyncScope();

        var db = scope.ServiceProvider
            .GetRequiredService<IntegrationDbContext>();

        var entity = new IntegrationEvent(
            eventId,
            "AppointmentCreated",
            "carebridge-api",
            """
            {"appointmentId":940001,"healthcareUnitId":900001}
            """);

        entity.MarkProcessed(
            """
            {"resourceType":"Appointment","status":"booked"}
            """);

        var pending = new IntegrationEvent(
            pendingId,
            "AppointmentCreated",
            "carebridge-api",
            """
            {"appointmentId":940002,"healthcareUnitId":900001}
            """);

        db.IntegrationEvents.AddRange(entity, pending);

        await db.SaveChangesAsync();
    }

    [Fact]
    public async Task Search_ReturnsPaginatedResults()
    {
        var result = await client
            .GetFromJsonAsync<IntegrationEventPage>(
                "/api/integrations?offset=0&limit=2");

        Assert.NotNull(result);
        Assert.Equal(0, result.Offset);
        Assert.Equal(2, result.Limit);
        Assert.Equal(2, result.Items.Count);
        Assert.True(result.Total >= 2);
    }

    [Fact]
    public async Task Search_FiltersProcessedEvents()
    {
        var result = await client
            .GetFromJsonAsync<IntegrationEventPage>(
                "/api/integrations?status=Processed&limit=100");

        Assert.NotNull(result);
        Assert.NotEmpty(result.Items);

        Assert.All(result.Items,
            item => Assert.Equal("Processed", item.Status));

        Assert.DoesNotContain(result.Items,
            item => item.EventId == pendingId);
    }

    [Fact]
    public async Task Search_FiltersPendingEvents()
    {
        var result = await client
            .GetFromJsonAsync<IntegrationEventPage>(
                "/api/integrations?status=Pending&limit=100");

        Assert.NotNull(result);
        Assert.NotEmpty(result.Items);

        Assert.All(result.Items,
            item => Assert.Equal("Pending", item.Status));

        Assert.Contains(result.Items,
            item => item.EventId == pendingId);

        Assert.DoesNotContain(result.Items,
            item => item.EventId == eventId);
    }

    [Theory]
    [InlineData("offset=-1")]
    [InlineData("limit=0")]
    [InlineData("limit=101")]
    [InlineData("status=Unknown")]
    [InlineData("status=99")]
    public async Task Search_RejectsInvalidParameters(
        string query)
    {
        using var response = await client.GetAsync(
            $"/api/integrations?{query}");

        Assert.Equal(
            HttpStatusCode.BadRequest,
            response.StatusCode);
    }

    [Fact]
    public async Task Get_ReturnsExistingEvent()
    {
        var result = await client
            .GetFromJsonAsync<IntegrationEventResponse>(
                $"/api/integrations/{eventId}");

        Assert.NotNull(result);
        Assert.Equal(eventId, result.EventId);
        Assert.Equal("AppointmentCreated", result.EventType);
        Assert.Equal("carebridge-api", result.SourceService);
        Assert.Equal("Processed", result.Status);
        Assert.NotNull(result.ProcessedAt);
    }

    [Fact]
    public async Task Get_ReturnsNotFoundForUnknownEvent()
    {
        using var response = await client.GetAsync(
            $"/api/integrations/{Guid.NewGuid()}");

        Assert.Equal(
            HttpStatusCode.NotFound,
            response.StatusCode);
    }

    [Fact]
    public async Task Get_DoesNotExposePayloads()
    {
        var json = await client.GetStringAsync(
            $"/api/integrations/{eventId}");

        using var document = JsonDocument.Parse(json);

        Assert.False(document.RootElement
            .TryGetProperty("payload", out _));

        Assert.False(document.RootElement
            .TryGetProperty("transformedPayload", out _));

        Assert.False(document.RootElement
            .TryGetProperty("errorMessage", out _));
    }

    [Fact]
    public async Task Summary_ReturnsConsistentCounts()
    {
        var result = await client
            .GetFromJsonAsync<IntegrationSummary>(
                "/api/integrations/summary");

        Assert.NotNull(result);
        Assert.True(result.Processed >= 1);
        Assert.True(result.Pending >= 1);

        Assert.Equal(
            result.Total,
            result.Pending + result.Processed + result.Failed);
    }

    public async Task DisposeAsync()
    {
        if (factory is null)
            return;

        try
        {
            await using var scope =
                factory.Services.CreateAsyncScope();

            var db = scope.ServiceProvider
                .GetRequiredService<IntegrationDbContext>();

            await db.IntegrationEvents
                .Where(e => e.EventId == eventId ||
                            e.EventId == pendingId)
                .ExecuteDeleteAsync();
        }
        finally
        {
            client?.Dispose();
            await factory.DisposeAsync();
        }
    }
}

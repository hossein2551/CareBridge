using System.IdentityModel.Tokens.Jwt;
using System.Net;
using System.Net.Http.Headers;
using System.Security.Claims;
using System.Security.Cryptography;
using System.Text.Json;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.AspNetCore.Hosting;
using Microsoft.AspNetCore.Mvc.Testing;
using Microsoft.Extensions.Configuration;
using Microsoft.Extensions.DependencyInjection;
using Microsoft.IdentityModel.Protocols;
using Microsoft.IdentityModel.Protocols.OpenIdConnect;
using Microsoft.IdentityModel.Tokens;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class IntegrationJwtValidationTests
{
    private const string Issuer =
        "https://keycloak.test/realms/carebridge";

    private const string Audience =
        "carebridge-integration-service";

    [Theory]
    [InlineData("ADMIN", 200)]
    [InlineData("DOCTOR", 403)]
    [InlineData("NURSE", 403)]
    [InlineData("UNKNOWN", 403)]
    [InlineData("", 403)]
    public async Task RealmRoles_AreEnforced(
        string role, int expectedStatus)
    {
        await VerifyAsync(
            role, Issuer, Audience, false, false,
            expectedStatus);
    }

    [Fact]
    public async Task WrongAudience_IsRejected()
    {
        await VerifyAsync(
            "ADMIN", Issuer, "carebridge-api",
            false, false, 401);
    }

    [Fact]
    public async Task WrongIssuer_IsRejected()
    {
        await VerifyAsync(
            "ADMIN", "https://untrusted.test/realms/carebridge",
            Audience, false, false, 401);
    }

    [Fact]
    public async Task ExpiredToken_IsRejected()
    {
        await VerifyAsync(
            "ADMIN", Issuer, Audience,
            true, false, 401);
    }

    [Fact]
    public async Task UntrustedSigningKey_IsRejected()
    {
        await VerifyAsync(
            "ADMIN", Issuer, Audience,
            false, true, 401);
    }

    [Fact]
    public async Task ExternalRoleClaim_CannotGrantAdminAccess()
    {
        await VerifyAsync(
            "NURSE", Issuer, Audience,
            false, false, 403, true);
    }

    private static async Task VerifyAsync(
        string role,
        string issuer,
        string audience,
        bool expired,
        bool untrustedKey,
        int expectedStatus,
        bool injectAdminClaim = false)
    {
        using var trustedRsa = RSA.Create(2048);
        using var untrustedRsa = RSA.Create(2048);

        var trustedKey = new RsaSecurityKey(trustedRsa)
        {
            KeyId = "trusted-test-key"
        };

        var otherKey = new RsaSecurityKey(untrustedRsa)
        {
            KeyId = "untrusted-test-key"
        };

        var connectionString =
            Environment.GetEnvironmentVariable(
                "ConnectionStrings__IntegrationDb")
            ?? throw new InvalidOperationException(
                "Integration database configuration missing");

        await using var factory =
            new WebApplicationFactory<Program>()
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
                                ["Keycloak:Authority"] = Issuer,
                                ["Keycloak:Audience"] = Audience,
                                ["Keycloak:RequireHttpsMetadata"] = "true"
                            });
                    });

                    builder.ConfigureServices(services =>
                    {
                        services.PostConfigure<JwtBearerOptions>(
                            JwtBearerDefaults.AuthenticationScheme,
                            options =>
                            {
                                var metadata =
                                    new OpenIdConnectConfiguration
                                    {
                                        Issuer = Issuer
                                    };

                                metadata.SigningKeys.Add(trustedKey);

                                options.ConfigurationManager =
                                    new StaticConfigurationManager<
                                        OpenIdConnectConfiguration>(
                                            metadata);
                            });
                    });
                });

        var claims = new List<Claim>
        {
            new("sub", Guid.NewGuid().ToString()),
            new(
                "realm_access",
                JsonSerializer.Serialize(new
                {
                    roles = string.IsNullOrEmpty(role)
                        ? Array.Empty<string>()
                        : new[] { role }
                }),
                JsonClaimValueTypes.Json)
        };

        if (injectAdminClaim)
        {
            claims.Add(new Claim(
                ClaimTypes.Role, "ADMIN"));
        }

        var now = DateTime.UtcNow;

        var jwt = new JwtSecurityToken(
            issuer: issuer,
            audience: audience,
            claims: claims,
            notBefore: now.AddMinutes(-10),
            expires: expired
                ? now.AddMinutes(-5)
                : now.AddMinutes(5),
            signingCredentials: new SigningCredentials(
                untrustedKey ? otherKey : trustedKey,
                SecurityAlgorithms.RsaSha256));

        var token = new JwtSecurityTokenHandler()
            .WriteToken(jwt);

        using var client = factory.CreateClient();

        client.DefaultRequestHeaders.Authorization =
            new AuthenticationHeaderValue("Bearer", token);

        using var response = await client.GetAsync(
            "/api/integrations");

        Assert.Equal(
            (HttpStatusCode)expectedStatus,
            response.StatusCode);
    }
}

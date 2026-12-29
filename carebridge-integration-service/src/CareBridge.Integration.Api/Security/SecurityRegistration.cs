using System.Security.Claims;
using System.Text.Json;
using Microsoft.AspNetCore.Authentication.JwtBearer;
using Microsoft.AspNetCore.Authorization;
using Microsoft.IdentityModel.Tokens;

namespace CareBridge.Integration.Api.Security;

public static class SecurityRegistration
{
    public static IServiceCollection AddIntegrationSecurity(
        this IServiceCollection services,
        IConfiguration configuration,
        IWebHostEnvironment environment)
    {
        services
            .AddAuthentication(
                JwtBearerDefaults.AuthenticationScheme)
            .AddJwtBearer();

        services.AddOptions<JwtBearerOptions>(
                JwtBearerDefaults.AuthenticationScheme)
            .Configure<IConfiguration, IWebHostEnvironment>(
                (options, configuration, environment) =>
            {
        var settings = configuration
            .GetSection(KeycloakOptions.SectionName)
            .Get<KeycloakOptions>() ?? new KeycloakOptions();

        if (!Uri.TryCreate(
                settings.Authority,
                UriKind.Absolute,
                out var authority) ||
            string.IsNullOrWhiteSpace(settings.Audience))
        {
            throw new InvalidOperationException(
                "Invalid Keycloak configuration");
        }

        if (!environment.IsDevelopment() &&
            !environment.IsEnvironment("Testing") &&
            (!settings.RequireHttpsMetadata ||
             authority.Scheme != Uri.UriSchemeHttps))
        {
            throw new InvalidOperationException(
                "HTTPS Keycloak metadata required outside development");
        }


                if (!string.IsNullOrWhiteSpace(settings.MetadataAddress))
                {
                    if (!Uri.TryCreate(
                            settings.MetadataAddress,
                            UriKind.Absolute,
                            out var metadataUri))
                    {
                        throw new InvalidOperationException(
                            "Invalid Keycloak metadata address");
                    }

                    if (metadataUri.Scheme != Uri.UriSchemeHttps &&
                        metadataUri.Scheme != Uri.UriSchemeHttp)
                    {
                        throw new InvalidOperationException(
                            "Invalid Keycloak metadata protocol");
                    }

                    if (settings.RequireHttpsMetadata &&
                        metadataUri.Scheme != Uri.UriSchemeHttps)
                    {
                        throw new InvalidOperationException(
                            "HTTPS Keycloak metadata required");
                    }

                    options.MetadataAddress = settings.MetadataAddress;
                }

                options.Authority = settings.Authority;
                options.Audience = settings.Audience;
                options.RequireHttpsMetadata =
                    settings.RequireHttpsMetadata;

                options.MapInboundClaims = false;
                options.IncludeErrorDetails = false;

                options.TokenValidationParameters =
                    new TokenValidationParameters
                    {
                        ValidateIssuer = true,
                        ValidIssuer = settings.Authority,
                        ValidateAudience = true,
                        ValidAudience = settings.Audience,
                        ValidateLifetime = true,
                        RequireExpirationTime = true,
                        RequireSignedTokens = true,
                        ValidateIssuerSigningKey = true,
                        ClockSkew = TimeSpan.FromSeconds(30),
                        NameClaimType = "preferred_username",
                        RoleClaimType = ClaimTypes.Role
                    };

                options.Events = new JwtBearerEvents
                {
                    OnTokenValidated = context =>
                    {
                        if (context.Principal?.Identity
                            is not ClaimsIdentity identity)
                        {
                            context.Fail("Invalid token identity");
                            return Task.CompletedTask;
                        }

                        foreach (var claim in identity
                            .FindAll(ClaimTypes.Role).ToArray())
                        {
                            identity.RemoveClaim(claim);
                        }

                        var realmAccess =
                            context.Principal.FindFirst(
                                "realm_access")?.Value;

                        if (string.IsNullOrWhiteSpace(realmAccess))
                            return Task.CompletedTask;

                        try
                        {
                            using var document =
                                JsonDocument.Parse(realmAccess);

                            if (document.RootElement.ValueKind
                                != JsonValueKind.Object)
                            {
                                context.Fail("Invalid realm roles");
                                return Task.CompletedTask;
                            }

                            if (document.RootElement.TryGetProperty(
                                    "roles", out var roles) &&
                                roles.ValueKind == JsonValueKind.Array)
                            {
                                foreach (var role in roles.EnumerateArray())
                                {
                                    if (role.ValueKind ==
                                        JsonValueKind.String &&
                                        !string.IsNullOrWhiteSpace(
                                            role.GetString()))
                                    {
                                        identity.AddClaim(
                                            new Claim(
                                                ClaimTypes.Role,
                                                role.GetString()!));
                                    }
                                }
                            }
                        }
                        catch (JsonException)
                        {
                            context.Fail("Invalid realm roles");
                        }

                        return Task.CompletedTask;
                    }
                };
            });

        services.AddAuthorization(options =>
        {
            var adminPolicy = new AuthorizationPolicyBuilder(
                    JwtBearerDefaults.AuthenticationScheme)
                .RequireAuthenticatedUser()
                .RequireRole("ADMIN")
                .Build();

            options.DefaultPolicy = adminPolicy;
            options.FallbackPolicy = adminPolicy;

            options.AddPolicy("IntegrationAdmin", adminPolicy);
        });

        return services;
    }
}

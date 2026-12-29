namespace CareBridge.Integration.Api.Security;

public sealed class KeycloakOptions
{
    public const string SectionName = "Keycloak";

    public string Authority { get; set; } =
        "http://localhost:8180/realms/carebridge";

    public string Audience { get; set; } =
        "carebridge-integration-service";

    public bool RequireHttpsMetadata { get; set; } = true;
    public string? MetadataAddress { get; set; }
}

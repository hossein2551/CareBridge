using System.Diagnostics;

namespace CareBridge.Integration.Api.Monitoring;

public static class IntegrationTracing
{
    public const string ServiceName =
        "carebridge-integration-service";

    public const string SourceName =
        "CareBridge.Integration";

    public static readonly ActivitySource Source =
        new(SourceName, "2.0.0");
}

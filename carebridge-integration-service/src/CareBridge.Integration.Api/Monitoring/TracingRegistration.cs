using OpenTelemetry.Resources;
using OpenTelemetry.Trace;

namespace CareBridge.Integration.Api.Monitoring;

public static class TracingRegistration
{
    public static IServiceCollection AddIntegrationTracing(
        this IServiceCollection services,
        IConfiguration configuration)
    {
        var enabled = configuration.GetValue<bool>(
            "Tracing:Enabled");

        if (!enabled)
            return services;

        services.AddOpenTelemetry()
            .ConfigureResource(resource =>
                resource.AddService(
                    IntegrationTracing.ServiceName,
                    serviceVersion: "2.0.0"))
            .WithTracing(tracing =>
            {
                tracing
                    .AddSource(IntegrationTracing.SourceName)
                    .AddAspNetCoreInstrumentation(options =>
                    {
                        options.Filter = context =>
                            !context.Request.Path.StartsWithSegments("/health")
                            && !context.Request.Path.StartsWithSegments("/metrics");
                    })
                    .AddHttpClientInstrumentation()
                    .AddOtlpExporter();
            });

        return services;
    }
}

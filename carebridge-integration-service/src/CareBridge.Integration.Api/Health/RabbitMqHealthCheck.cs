using CareBridge.Integration.Infrastructure.Messaging;
using Microsoft.Extensions.Diagnostics.HealthChecks;
using Microsoft.Extensions.Options;

namespace CareBridge.Integration.Api.Health;

public sealed class RabbitMqHealthCheck(
    ConsumerConnectionState state,
    IOptions<RabbitMqOptions> options) : IHealthCheck
{
    public Task<HealthCheckResult> CheckHealthAsync(
        HealthCheckContext context,
        CancellationToken cancellationToken = default)
    {
        if (!options.Value.ConsumerEnabled)
        {
            return Task.FromResult(
                HealthCheckResult.Healthy(
                    "Consumer intentionally disabled"));
        }

        return Task.FromResult(
            state.IsConnected
                ? HealthCheckResult.Healthy()
                : HealthCheckResult.Unhealthy(
                    "RabbitMQ consumer unavailable"));
    }
}

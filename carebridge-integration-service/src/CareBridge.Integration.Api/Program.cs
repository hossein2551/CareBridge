using Microsoft.Extensions.Logging;
using CareBridge.Integration.Api.Monitoring;
using Prometheus;
using Microsoft.AspNetCore.Diagnostics.HealthChecks;
using CareBridge.Integration.Api.Health;
using CareBridge.Integration.Api.Security;
using CareBridge.Integration.Infrastructure.Messaging;
using CareBridge.Integration.Api.Messaging;
using CareBridge.Integration.Application.Services;
using CareBridge.Integration.Application.Interfaces;
using CareBridge.Integration.Infrastructure.Persistence;
using Microsoft.EntityFrameworkCore;

var builder = WebApplication.CreateBuilder(args);

builder.Logging.Configure(options =>
{
    options.ActivityTrackingOptions =
        ActivityTrackingOptions.TraceId |
        ActivityTrackingOptions.SpanId |
        ActivityTrackingOptions.ParentId;
});

builder.Logging.ClearProviders();

builder.Logging.AddJsonConsole(options =>
{
    options.IncludeScopes = true;
    options.UseUtcTimestamp = true;
    options.TimestampFormat = "yyyy-MM-ddTHH:mm:ss.fffZ";
});

var connectionString =
    builder.Configuration.GetConnectionString("IntegrationDb")
    ?? throw new InvalidOperationException(
        "ConnectionStrings:IntegrationDb is required.");

builder.Services.AddDbContext<IntegrationDbContext>(
    (services, options) =>
    {
        var configuration =
            services.GetRequiredService<IConfiguration>();

        var databaseConnectionString =
            configuration.GetConnectionString("IntegrationDb")
            ?? throw new InvalidOperationException(
                "Integration database configuration missing");

        options.UseNpgsql(databaseConnectionString);
    });

builder.Services.AddScoped<
    IIntegrationEventRepository,
    IntegrationEventRepository>();

builder.Services.AddScoped<IEventTransformer, AppointmentEventTransformer>();
builder.Services.AddScoped<IIntegrationEventProcessor, IntegrationEventProcessor>();

builder.Services.AddOptions<RabbitMqOptions>()
    .Bind(builder.Configuration.GetSection(RabbitMqOptions.SectionName))
    .Validate(o => o.PrefetchCount > 0
        && o.Port > 0 && o.Port <= 65535
        && o.RetryInitialDelayMs > 0
        && o.RetryMaxDelayMs >= o.RetryInitialDelayMs
        && double.IsFinite(o.RetryMultiplier)
        && o.RetryMultiplier >= 1
        && o.RetryJitter >= 0 && o.RetryJitter <= 1
        && !string.IsNullOrWhiteSpace(o.Queue)
        && (!o.ConsumerEnabled ||
            !string.IsNullOrWhiteSpace(o.Password)),
        "Invalid RabbitMQ configuration")
    .ValidateOnStart();

builder.Services.AddSingleton<AppointmentEventParser>();
builder.Services.AddSingleton<IIntegrationCommitBarrier,
    NoOpIntegrationCommitBarrier>();

builder.Services.AddHostedService<IntegrationConsumer>();

builder.Services.AddScoped<IIntegrationEventReader, IntegrationEventReader>();

builder.Services.AddControllers();
builder.Services.AddOpenApi(options =>
{
    options.AddDocumentTransformer<JwtOpenApiDocumentTransformer>();
});
builder.Services.AddSingleton<ConsumerConnectionState>();

builder.Services.AddHealthChecks()
    .AddCheck<DatabaseHealthCheck>(
        "postgresql",
        tags: new[] { "ready" },
        timeout: TimeSpan.FromSeconds(5))
    .AddCheck<RabbitMqHealthCheck>(
        "rabbitmq",
        tags: new[] { "ready" },
        timeout: TimeSpan.FromSeconds(5));

builder.Services.AddIntegrationSecurity(builder.Configuration, builder.Environment);

builder.Services.AddIntegrationTracing(builder.Configuration);

var app = builder.Build();

if (app.Configuration.GetValue<bool>("Database:ApplyMigrations"))
{
    await using var scope = app.Services.CreateAsyncScope();

    var database = scope.ServiceProvider
        .GetRequiredService<IntegrationDbContext>();

    await database.Database.MigrateAsync();
}

if (app.Environment.IsDevelopment())
{
    app.MapOpenApi().AllowAnonymous();
}

var managementPort =
    app.Configuration.GetValue<int?>("Metrics:ManagementPort");

if (managementPort.HasValue)
{
    app.Use(async (context, next) =>
    {
        var isMetrics = string.Equals(
            context.Request.Path.Value?.TrimEnd('/'),
            "/metrics",
            StringComparison.OrdinalIgnoreCase);

        if (context.Connection.LocalPort == managementPort.Value)
        {
            if (!isMetrics)
            {
                context.Response.StatusCode = 404;
                return;
            }
        }
        else if (isMetrics)
        {
            context.Response.StatusCode = 404;
            return;
        }

        await next(context);
    });
}

app.UseRouting();
app.UseHttpMetrics();

app.UseAuthentication();
app.UseAuthorization();

app.MapControllers();



if (managementPort.HasValue)
{
    if (managementPort.Value is < 1024 or > 65535)
        throw new InvalidOperationException(
            "Invalid metrics management port");



    app.MapMetrics("/metrics").AllowAnonymous();
}
else
{
    app.MapMetrics("/metrics")
        .RequireAuthorization("IntegrationAdmin");
}
app.MapHealthChecks("/health/live",
    new HealthCheckOptions
    {
        Predicate = _ => false
    }).AllowAnonymous();

app.MapHealthChecks("/health/ready",
    new HealthCheckOptions
    {
        Predicate = check => check.Tags.Contains("ready")
    }).AllowAnonymous();

app.Run();

public partial class Program { }

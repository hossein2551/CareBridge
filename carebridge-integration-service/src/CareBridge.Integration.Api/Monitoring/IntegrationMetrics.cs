using Prometheus;

namespace CareBridge.Integration.Api.Monitoring;

public static class IntegrationMetrics
{
    public static readonly Counter ProcessedEvents =
        Metrics.CreateCounter(
            "carebridge_integration_events_processed_total",
            "Successfully processed integration events");

    public static readonly Counter DuplicateEvents =
        Metrics.CreateCounter(
            "carebridge_integration_events_duplicate_total",
            "Duplicate integration events detected");

    public static readonly Counter RejectedEvents =
        Metrics.CreateCounter(
            "carebridge_integration_events_rejected_total",
            "Permanently rejected integration events");

    public static readonly Counter ProcessingFailures =
        Metrics.CreateCounter(
            "carebridge_integration_processing_failures_total",
            "Transient integration processing failures");

    public static readonly Counter ConnectionFailures =
        Metrics.CreateCounter(
            "carebridge_integration_connection_failures_total",
            "RabbitMQ connection or consumer session failures");

    public static readonly Gauge ConsumerConnected =
        Metrics.CreateGauge(
            "carebridge_integration_consumer_connected",
            "RabbitMQ consumer connection state");

    public static readonly Histogram ProcessingDuration =
        Metrics.CreateHistogram(
            "carebridge_integration_processing_duration_seconds",
            "Integration event processing duration",
            new HistogramConfiguration
            {
                Buckets = Histogram.ExponentialBuckets(
                    0.005, 2, 14)
            });
}

using CareBridge.Integration.Api.Monitoring;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class IntegrationCustomMetricsTests
{
    [Fact]
    public void ProcessedCounter_Increments()
    {
        var before = IntegrationMetrics.ProcessedEvents.Value;
        IntegrationMetrics.ProcessedEvents.Inc();
        Assert.True(
            IntegrationMetrics.ProcessedEvents.Value >= before + 1);
    }

    [Fact]
    public void DuplicateCounter_Increments()
    {
        var before = IntegrationMetrics.DuplicateEvents.Value;
        IntegrationMetrics.DuplicateEvents.Inc();
        Assert.True(
            IntegrationMetrics.DuplicateEvents.Value >= before + 1);
    }

    [Fact]
    public void RejectedCounter_Increments()
    {
        var before = IntegrationMetrics.RejectedEvents.Value;
        IntegrationMetrics.RejectedEvents.Inc();
        Assert.True(
            IntegrationMetrics.RejectedEvents.Value >= before + 1);
    }

    [Fact]
    public void ProcessingFailureCounter_Increments()
    {
        var before = IntegrationMetrics.ProcessingFailures.Value;
        IntegrationMetrics.ProcessingFailures.Inc();
        Assert.True(
            IntegrationMetrics.ProcessingFailures.Value >= before + 1);
    }

    [Fact]
    public void ConnectionFailureCounter_Increments()
    {
        var before = IntegrationMetrics.ConnectionFailures.Value;
        IntegrationMetrics.ConnectionFailures.Inc();
        Assert.True(
            IntegrationMetrics.ConnectionFailures.Value >= before + 1);
    }

    [Fact]
    public void ProcessingDuration_RecordsObservation()
    {
        var before = IntegrationMetrics.ProcessingDuration.Count;

        IntegrationMetrics.ProcessingDuration.Observe(0.025);

        Assert.True(
            IntegrationMetrics.ProcessingDuration.Count >= before + 1);
    }
}

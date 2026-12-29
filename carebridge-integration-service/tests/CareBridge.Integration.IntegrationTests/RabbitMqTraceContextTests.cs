using System.Diagnostics;
using System.Text;
using CareBridge.Integration.Api.Monitoring;
using RabbitMQ.Client;
using Xunit;

namespace CareBridge.Integration.IntegrationTests;

public sealed class RabbitMqTraceContextTests
{
    private const string TraceId =
        "4bf92f3577b34da6a3ce929d0e0e4736";

    private const string SpanId =
        "00f067aa0ba902b7";

    private const string TraceParent =
        "00-" + TraceId + "-" + SpanId + "-01";

    [Fact]
    public void Extract_ValidTraceParent_PreservesContext()
    {
        var properties = new BasicProperties
        {
            Headers = new Dictionary<string, object?>
            {
                ["traceparent"] = Encoding.UTF8.GetBytes(TraceParent),
                ["tracestate"] = Encoding.UTF8.GetBytes("vendor=value")
            }
        };

        var context = RabbitMqTraceContext.Extract(properties);

        Assert.Equal(TraceId, context.TraceId.ToString());
        Assert.Equal(SpanId, context.SpanId.ToString());
        Assert.Equal("vendor=value", context.TraceState);
        Assert.True(context.IsRemote);
        Assert.Equal(ActivityTraceFlags.Recorded, context.TraceFlags);
    }

    [Fact]
    public void Extract_StringHeader_IsSupported()
    {
        var properties = new BasicProperties
        {
            Headers = new Dictionary<string, object?>
            {
                ["traceparent"] = TraceParent
            }
        };

        var context = RabbitMqTraceContext.Extract(properties);

        Assert.Equal(TraceId, context.TraceId.ToString());
    }

    [Fact]
    public void Extract_MissingHeaders_ReturnsDefault()
    {
        Assert.Equal(
            default(ActivityContext),
            RabbitMqTraceContext.Extract(new BasicProperties()));
    }

    [Theory]
    [InlineData("")]
    [InlineData("invalid")]
    [InlineData("00-00000000000000000000000000000000-00f067aa0ba902b7-01")]
    [InlineData("00-4bf92f3577b34da6a3ce929d0e0e4736-0000000000000000-01")]
    public void Extract_InvalidTraceParent_ReturnsDefault(string value)
    {
        var properties = new BasicProperties
        {
            Headers = new Dictionary<string, object?>
            {
                ["traceparent"] = Encoding.UTF8.GetBytes(value)
            }
        };

        Assert.Equal(
            default(ActivityContext),
            RabbitMqTraceContext.Extract(properties));
    }

    [Fact]
    public void Extract_InvalidUtf8_ReturnsDefault()
    {
        var properties = new BasicProperties
        {
            Headers = new Dictionary<string, object?>
            {
                ["traceparent"] = new byte[] { 0xFF, 0xFE }
            }
        };

        Assert.Equal(
            default(ActivityContext),
            RabbitMqTraceContext.Extract(properties));
    }

    [Fact]
    public void Extract_OversizedHeader_ReturnsDefault()
    {
        var properties = new BasicProperties
        {
            Headers = new Dictionary<string, object?>
            {
                ["traceparent"] = new string('a', 513)
            }
        };

        Assert.Equal(
            default(ActivityContext),
            RabbitMqTraceContext.Extract(properties));
    }

    [Fact]
    public void ConsumerSpan_PreservesParentTrace()
    {
        using var listener = new ActivityListener
        {
            ShouldListenTo = source =>
                source.Name == IntegrationTracing.SourceName,

            Sample = (ref ActivityCreationOptions<ActivityContext> _) =>
                ActivitySamplingResult.AllDataAndRecorded
        };

        ActivitySource.AddActivityListener(listener);

        var properties = new BasicProperties
        {
            Headers = new Dictionary<string, object?>
            {
                ["traceparent"] = TraceParent
            }
        };

        using var activity = IntegrationTracing.Source.StartActivity(
            "integration test",
            ActivityKind.Consumer,
            RabbitMqTraceContext.Extract(properties));

        Assert.NotNull(activity);
        Assert.Equal(TraceId, activity.TraceId.ToString());
        Assert.Equal(SpanId, activity.ParentSpanId.ToString());
        Assert.Equal(ActivityKind.Consumer, activity.Kind);
        Assert.NotEqual(SpanId, activity.SpanId.ToString());
    }
}

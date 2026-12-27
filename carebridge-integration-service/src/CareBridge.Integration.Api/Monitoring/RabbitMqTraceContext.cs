using System.Diagnostics;
using System.Text;
using RabbitMQ.Client;

namespace CareBridge.Integration.Api.Monitoring;

public static class RabbitMqTraceContext
{
    private static readonly UTF8Encoding StrictUtf8 =
        new(false, true);

    public static ActivityContext Extract(
        IReadOnlyBasicProperties properties)
    {
        var traceParent = ReadHeader(
            properties.Headers, "traceparent", 512);

        var traceState = ReadHeader(
            properties.Headers, "tracestate", 512);

        return ActivityContext.TryParse(
            traceParent,
            traceState,
            isRemote: true,
            out var context)
                ? context
                : default;
    }

    private static string? ReadHeader(
        IDictionary<string, object?>? headers,
        string name,
        int maxLength)
    {
        if (headers is null ||
            !headers.TryGetValue(name, out var value))
        {
            return null;
        }

        try
        {
            return value switch
            {
                string text when text.Length <= maxLength
                    => text,

                byte[] bytes when bytes.Length <= maxLength
                    => StrictUtf8.GetString(bytes),

                ReadOnlyMemory<byte> bytes
                    when bytes.Length <= maxLength
                    => StrictUtf8.GetString(bytes.Span),

                _ => null
            };
        }
        catch (DecoderFallbackException)
        {
            return null;
        }
    }
}

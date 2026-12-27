using CareBridge.Integration.Api.Monitoring;
namespace CareBridge.Integration.Api.Health;

public sealed class ConsumerConnectionState
{
    private int connected;

    public bool IsConnected =>
        Volatile.Read(ref connected) == 1;

    public void SetConnected(bool value)
    {
        Interlocked.Exchange(
            ref connected, value ? 1 : 0);

        IntegrationMetrics.ConsumerConnected.Set(
            value ? 1 : 0);
    }
}

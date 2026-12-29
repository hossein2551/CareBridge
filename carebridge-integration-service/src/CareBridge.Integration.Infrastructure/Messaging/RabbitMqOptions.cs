namespace CareBridge.Integration.Infrastructure.Messaging;

public sealed class RabbitMqOptions
{
    public const string SectionName = "RabbitMq";

    public string Host { get; set; } = "127.0.0.1";
    public int Port { get; set; } = 5672;
    public string Username { get; set; } = "carebridge";
    public string Password { get; set; } = string.Empty;
    public string VirtualHost { get; set; } = "/";
    public string Queue { get; set; } = "carebridge.integration";
    public ushort PrefetchCount { get; set; } = 10;
    public bool ConsumerEnabled { get; set; } = false;
    public int RetryInitialDelayMs { get; set; } = 5000;
    public int RetryMaxDelayMs { get; set; } = 300000;
    public double RetryMultiplier { get; set; } = 2.0;
    public double RetryJitter { get; set; } = 0.2;
}

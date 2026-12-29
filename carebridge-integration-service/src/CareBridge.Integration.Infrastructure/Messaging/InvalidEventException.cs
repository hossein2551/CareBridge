namespace CareBridge.Integration.Infrastructure.Messaging;

public sealed class InvalidEventException(string message)
    : Exception(message);

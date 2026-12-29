using CareBridge.Integration.Application.Contracts;

namespace CareBridge.Integration.Application.Interfaces;

public interface IEventTransformer
{
    string Transform(IncomingIntegrationEvent integrationEvent);
}

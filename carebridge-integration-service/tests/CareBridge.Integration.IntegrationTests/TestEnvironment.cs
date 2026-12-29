namespace CareBridge.Integration.IntegrationTests;

internal static class TestEnvironment
{
    public static string KeycloakAuthority =>
        Environment.GetEnvironmentVariable(
            "INTEGRATION_TEST_KEYCLOAK_AUTHORITY")
        ?? "http://localhost:8280/realms/carebridge";

    public static string KeycloakClientSecret =>
        Environment.GetEnvironmentVariable(
            "INTEGRATION_TEST_KEYCLOAK_CLIENT_SECRET")
        ?? Environment.GetEnvironmentVariable(
            "KUBE_E2E_CLIENT_SECRET")
        ?? throw new InvalidOperationException(
            "Test Keycloak client secret missing");

    public static string RabbitMqHost =>
        Environment.GetEnvironmentVariable(
            "INTEGRATION_TEST_RABBITMQ_HOST")
        ?? "127.0.0.1";

    public static int RabbitMqPort =>
        int.Parse(
            Environment.GetEnvironmentVariable(
                "INTEGRATION_TEST_RABBITMQ_PORT")
            ?? "5673");

    public static string RabbitMqUsername =>
        Environment.GetEnvironmentVariable(
            "INTEGRATION_TEST_RABBITMQ_USERNAME")
        ?? "carebridge";

    public static string RabbitMqPassword =>
        Environment.GetEnvironmentVariable(
            "INTEGRATION_TEST_RABBITMQ_PASSWORD")
        ?? Environment.GetEnvironmentVariable(
            "RABBITMQ_PASSWORD")
        ?? throw new InvalidOperationException(
            "Test RabbitMQ password missing");
}

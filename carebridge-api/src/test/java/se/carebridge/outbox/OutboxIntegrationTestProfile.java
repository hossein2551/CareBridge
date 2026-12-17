package se.carebridge.outbox;

import java.util.Map;

import io.quarkus.test.junit.QuarkusTestProfile;

public class OutboxIntegrationTestProfile
        implements QuarkusTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {

        return Map.of(
            "quarkus.datasource.jdbc.url",
            "jdbc:postgresql://127.0.0.1:5432/carebridge_test_db",

            "carebridge.rabbitmq.enabled",
            "true",

            "carebridge.rabbitmq.host",
            "127.0.0.1",

            "carebridge.rabbitmq.port",
            "5673",

            "carebridge.rabbitmq.virtual-host",
            "/",

            "carebridge.outbox.publisher.enabled",
            "false",

            "quarkus.scheduler.enabled",
            "false"
        );
    }
}
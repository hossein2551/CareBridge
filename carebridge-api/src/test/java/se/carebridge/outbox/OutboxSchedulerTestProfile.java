package se.carebridge.outbox;

import java.util.HashMap;
import java.util.Map;

public class OutboxSchedulerTestProfile
        extends OutboxIntegrationTestProfile {

    @Override
    public Map<String, String> getConfigOverrides() {

        Map<String, String> config =
            new HashMap<>(super.getConfigOverrides());

        config.put(
            "carebridge.outbox.publisher.enabled",
            "true"
        );

        config.put(
            "quarkus.scheduler.enabled",
            "true"
        );

        config.put(
            "carebridge.outbox.publisher.interval",
            "1s"
        );

        config.put(
            "carebridge.outbox.publisher.batch-size",
            "3"
        );

        return config;
    }
}
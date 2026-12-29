package se.carebridge.audit.messaging;

import io.quarkus.test.junit.QuarkusTestProfile;

import java.util.Map;

public class AuditSchedulerTestProfile
        implements QuarkusTestProfile {



    @Override
    public Map<String, String> getConfigOverrides() {

        return Map.ofEntries(

            Map.entry(
                "quarkus.datasource.jdbc.url",
                "jdbc:postgresql://127.0.0.1:5432/carebridge_audit_test_db"
            ),

            Map.entry(
                "quarkus.datasource.username",
                "carebridge_audit_user"
            ),

            Map.entry(
                "quarkus.scheduler.enabled",
                "true"
            ),

            Map.entry(
                "carebridge.rabbitmq.host",
                "127.0.0.1"
            ),

            Map.entry(
                "carebridge.rabbitmq.port",
                "5673"
            ),

            Map.entry(
                "carebridge.rabbitmq.virtual-host",
                "/"
            ),


            Map.entry(
                "carebridge.audit.consumer.enabled",
                "true"
            ),

            Map.entry(
                "carebridge.audit.consumer.prefetch",
                "1"
            ),

            Map.entry(
                "carebridge.audit.scheduler.enabled",
                "true"
            ),

            Map.entry(
                "carebridge.audit.scheduler.interval",
                "1s"
            ),

            Map.entry(
                "carebridge.audit.retry.initial-delay-ms",
                "1000"
            ),

            Map.entry(
                "carebridge.audit.retry.max-delay-ms",
                "4000"
            ),

            Map.entry(
                "carebridge.audit.retry.multiplier",
                "2.0"
            ),

            Map.entry(
                "carebridge.audit.retry.jitter",
                "0.0"
            )
        );
    }
}

package se.carebridge.notification.messaging;

import io.quarkus.test.junit.QuarkusTestProfile;

import java.util.Map;

public class NotificationSchedulerTestProfile
        implements QuarkusTestProfile {



    @Override
    public Map<String, String> getConfigOverrides() {

        return Map.ofEntries(

            Map.entry(
                "quarkus.datasource.jdbc.url",
                "jdbc:postgresql://127.0.0.1:5432/carebridge_notification_test_db"
            ),

            Map.entry(
                "quarkus.datasource.username",
                "carebridge_notification_user"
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
                "carebridge.notification.consumer.enabled",
                "true"
            ),

            Map.entry(
                "carebridge.notification.consumer.prefetch",
                "1"
            ),

            Map.entry(
                "carebridge.notification.scheduler.enabled",
                "true"
            ),

            Map.entry(
                "carebridge.notification.scheduler.interval",
                "1s"
            ),

            Map.entry(
                "carebridge.notification.retry.initial-delay-ms",
                "1000"
            ),

            Map.entry(
                "carebridge.notification.retry.max-delay-ms",
                "4000"
            ),

            Map.entry(
                "carebridge.notification.retry.multiplier",
                "2.0"
            ),

            Map.entry(
                "carebridge.notification.retry.jitter",
                "0.0"
            )
        );
    }
}

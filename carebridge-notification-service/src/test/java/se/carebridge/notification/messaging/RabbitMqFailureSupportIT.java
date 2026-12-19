package se.carebridge.notification.messaging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;

class RabbitMqFailureSupportIT {

    private final RabbitMqFailureSupport support =
        new RabbitMqFailureSupport();

    @Test
    @Timeout(100)
    void shouldVerifyIsolatedTestBroker() {

        assertDoesNotThrow(
            support::verifyIsolation
        );
    }

    @Test
    @Timeout(200)
    void shouldVerifyHealthyTestBroker() {

        assertDoesNotThrow(
            support::verifyHealthy
        );
    }

    @Test
    @Timeout(5)
    void shouldFailWhenConditionNeverBecomesTrue() {

        assertThrows(
            AssertionError.class,
            () -> support.waitUntil(
                () -> false,
                Duration.ofMillis(500),
                "Controlled timeout"
            )
        );
    }
}
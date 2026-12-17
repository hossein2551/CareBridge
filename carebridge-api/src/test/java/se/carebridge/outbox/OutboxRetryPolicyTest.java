package se.carebridge.outbox;

import java.time.Duration;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class OutboxRetryPolicyTest {

    private OutboxRetryPolicy policy;

    @BeforeEach
    void setUp() {

        policy = new OutboxRetryPolicy();

        policy.initialDelayMs = 5000;
        policy.maxDelayMs = 300000;
        policy.multiplier = 2.0;
        policy.jitter = 0.2;

        policy.validateConfiguration();
    }

    @Test
    void shouldAcceptValidConfiguration() {

        assertDoesNotThrow(
            policy::validateConfiguration
        );
    }

    @Test
    void shouldUseInitialDelayForFirstRetry() {

        assertEquals(
            Duration.ofSeconds(5),
            policy.calculateDelay(1, 0.5)
        );
    }

    @Test
    void shouldIncreaseDelayExponentially() {

        long[] expected = {
            5000, 10000, 20000,
            40000, 80000, 160000
        };

        for (int i = 0; i < expected.length; i++) {

            assertEquals(
                Duration.ofMillis(expected[i]),
                policy.calculateDelay(i + 1, 0.5)
            );
        }
    }

    @Test
    void shouldRespectMaximumDelay() {

        assertEquals(
            Duration.ofMinutes(5),
            policy.calculateDelay(10, 0.5)
        );
    }

    @Test
    void shouldApplyNegativeJitter() {

        assertEquals(
            Duration.ofSeconds(4),
            policy.calculateDelay(1, 0.0)
        );
    }

    @Test
    void shouldApplyPositiveJitter() {

        assertEquals(
            Duration.ofSeconds(6),
            policy.calculateDelay(1, 1.0)
        );
    }

    @Test
    void shouldRespectMaximumDelayAfterJitter() {

        assertEquals(
            Duration.ofMinutes(5),
            policy.calculateDelay(20, 1.0)
        );
    }

    @Test
    void shouldHandleVeryLargeRetryCount() {

        assertEquals(
            Duration.ofMinutes(5),
            policy.calculateDelay(
                Integer.MAX_VALUE,
                0.5
            )
        );
    }

    @Test
    void shouldSupportDisabledJitter() {

        policy.jitter = 0.0;
        policy.validateConfiguration();

        assertEquals(
            Duration.ofSeconds(10),
            policy.calculateDelay(2, 0.0)
        );

        assertEquals(
            Duration.ofSeconds(10),
            policy.calculateDelay(2, 1.0)
        );
    }

    @Test
    void shouldSupportConstantRetryDelay() {

        policy.multiplier = 1.0;
        policy.jitter = 0.0;
        policy.validateConfiguration();

        assertEquals(
            Duration.ofSeconds(5),
            policy.calculateDelay(
                Integer.MAX_VALUE,
                0.5
            )
        );
    }

    @Test
    void shouldRejectInvalidRetryCount() {

        assertThrows(
            IllegalArgumentException.class,
            () -> policy.calculateDelay(0, 0.5)
        );

        assertThrows(
            IllegalArgumentException.class,
            () -> policy.calculateDelay(-1, 0.5)
        );
    }

    @Test
    void shouldRejectInvalidRandomValue() {

        double[] invalidValues = {
            -0.1,
            1.1,
            Double.NaN,
            Double.POSITIVE_INFINITY,
            Double.NEGATIVE_INFINITY
        };

        for (double value : invalidValues) {

            assertThrows(
                IllegalArgumentException.class,
                () -> policy.calculateDelay(1, value)
            );
        }
    }

    @Test
    void shouldRejectInvalidInitialDelay() {

        policy.initialDelayMs = 0;

        assertThrows(
            IllegalArgumentException.class,
            policy::validateConfiguration
        );

        policy.initialDelayMs = -100;

        assertThrows(
            IllegalArgumentException.class,
            policy::validateConfiguration
        );
    }

    @Test
    void shouldRejectInvalidMaximumDelay() {

        policy.maxDelayMs = 1000;

        assertThrows(
            IllegalArgumentException.class,
            policy::validateConfiguration
        );
    }

    @Test
    void shouldRejectInvalidMultiplier() {

        double[] invalidValues = {
            0.0,
            0.5,
            -2.0,
            Double.NaN,
            Double.POSITIVE_INFINITY
        };

        for (double value : invalidValues) {

            policy.multiplier = value;

            assertThrows(
                IllegalArgumentException.class,
                policy::validateConfiguration
            );
        }
    }

    @Test
    void shouldRejectInvalidJitter() {

        double[] invalidValues = {
            -0.1,
            1.0,
            1.5,
            Double.NaN,
            Double.POSITIVE_INFINITY
        };

        for (double value : invalidValues) {

            policy.jitter = value;

            assertThrows(
                IllegalArgumentException.class,
                policy::validateConfiguration
            );
        }
    }
}

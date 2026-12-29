package se.carebridge.notification.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class NotificationRetryPolicyTest {

    private NotificationRetryPolicy policy;

    @BeforeEach
    void setUp() {
        policy = new NotificationRetryPolicy();

        policy.initialDelayMs = 5000;
        policy.maxDelayMs = 300000;
        policy.multiplier = 2.0;
        policy.jitter = 0.0;
    }

    @Test
    void shouldUseInitialDelay() {
        assertEquals(5000L, policy.calculateDelayMs(1));
    }

    @Test
    void shouldDoubleDelayOnSecondAttempt() {
        assertEquals(10000L, policy.calculateDelayMs(2));
    }

    @Test
    void shouldIncreaseDelayExponentially() {
        assertEquals(20000L, policy.calculateDelayMs(3));
        assertEquals(40000L, policy.calculateDelayMs(4));
        assertEquals(80000L, policy.calculateDelayMs(5));
        assertEquals(160000L, policy.calculateDelayMs(6));
    }

    @Test
    void shouldRespectMaximumDelay() {
        assertEquals(300000L, policy.calculateDelayMs(7));
        assertEquals(300000L, policy.calculateDelayMs(100));
    }

    @Test
    void shouldHandleExtremelyLargeAttempt() {
        assertEquals(
            300000L,
            policy.calculateDelayMs(Integer.MAX_VALUE)
        );
    }

    @Test
    void shouldRejectZeroAttempt() {
        assertThrows(
            IllegalArgumentException.class,
            () -> policy.calculateDelayMs(0)
        );
    }

    @Test
    void shouldRejectNegativeAttempt() {
        assertThrows(
            IllegalArgumentException.class,
            () -> policy.calculateDelayMs(-1)
        );
    }

    @Test
    void shouldKeepJitterWithinConfiguredRange() {

        policy.jitter = 0.2;

        for (int i = 0; i < 1000; i++) {

            long delay = policy.calculateDelayMs(1);

            assertTrue(delay >= 4000L);
            assertTrue(delay <= 6000L);
        }
    }

    @Test
    void shouldRespectMaximumDelayWithJitter() {

        policy.jitter = 0.2;

        for (int i = 0; i < 1000; i++) {

            long delay = policy.calculateDelayMs(100);

            assertTrue(delay >= 240000L);
            assertTrue(delay <= 300000L);
        }
    }

    @Test
    void shouldNeverReturnZeroDelay() {

        policy.initialDelayMs = 1;
        policy.jitter = 0.99;

        for (int i = 0; i < 1000; i++) {
            assertTrue(policy.calculateDelayMs(1) >= 1L);
        }
    }

    @Test
    void shouldSupportConstantDelay() {

        policy.multiplier = 1.0;

        assertEquals(5000L, policy.calculateDelayMs(100));
    }

    @Test
    void shouldRejectInvalidInitialDelay() {

        policy.initialDelayMs = 0;

        assertThrows(
            IllegalStateException.class,
            () -> policy.calculateDelayMs(1)
        );
    }

    @Test
    void shouldRejectMaximumBelowInitialDelay() {

        policy.maxDelayMs = 1000;

        assertThrows(
            IllegalStateException.class,
            () -> policy.calculateDelayMs(1)
        );
    }

    @Test
    void shouldRejectInvalidMultiplier() {

        for (double value : new double[] {
            0.5,
            -1.0,
            Double.NaN,
            Double.POSITIVE_INFINITY
        }) {

            policy.multiplier = value;

            assertThrows(
                IllegalStateException.class,
                () -> policy.calculateDelayMs(1)
            );
        }
    }

    @Test
    void shouldRejectInvalidJitter() {

        for (double value : new double[] {
            -0.1,
            1.0,
            1.5,
            Double.NaN,
            Double.POSITIVE_INFINITY
        }) {

            policy.jitter = value;

            assertThrows(
                IllegalStateException.class,
                () -> policy.calculateDelayMs(1)
            );
        }
    }

    @Test
    void shouldSupportCustomConfiguration() {

        policy.initialDelayMs = 100;
        policy.maxDelayMs = 1000;
        policy.multiplier = 3.0;

        assertEquals(100L, policy.calculateDelayMs(1));
        assertEquals(300L, policy.calculateDelayMs(2));
        assertEquals(900L, policy.calculateDelayMs(3));
        assertEquals(1000L, policy.calculateDelayMs(4));
    }
}
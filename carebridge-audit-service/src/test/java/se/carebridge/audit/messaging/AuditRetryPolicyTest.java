package se.carebridge.audit.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuditRetryPolicyTest {

    private AuditRetryPolicy policy;

    @BeforeEach
    void setUp() {

        policy = new AuditRetryPolicy();

        policy.initialDelayMs = 5000;
        policy.maxDelayMs = 300000;
        policy.multiplier = 2.0;
        policy.jitter = 0.0;
    }

    @Test
    void shouldUseInitialDelayForFirstAttempt() {

        assertEquals(
            5000L,
            policy.calculateDelayMs(1)
        );
    }

    @Test
    void shouldIncreaseDelayExponentially() {

        assertEquals(10000L, policy.calculateDelayMs(2));
        assertEquals(20000L, policy.calculateDelayMs(3));
        assertEquals(40000L, policy.calculateDelayMs(4));
        assertEquals(80000L, policy.calculateDelayMs(5));
        assertEquals(160000L, policy.calculateDelayMs(6));

        System.out.println(
            "Exponential backoff: VERIFIED"
        );
    }

    @Test
    void shouldRespectMaximumDelay() {

        assertEquals(
            300000L,
            policy.calculateDelayMs(7)
        );

        assertEquals(
            300000L,
            policy.calculateDelayMs(100)
        );
    }

    @Test
    void shouldHandleExtremelyLargeAttemptNumber() {

        assertEquals(
            300000L,
            policy.calculateDelayMs(Integer.MAX_VALUE)
        );

        System.out.println(
            "Extreme retry attempt protection: VERIFIED"
        );
    }

    @Test
    void shouldKeepJitterWithinExpectedRange() {

        policy.jitter = 0.2;

        for (int i = 0; i < 1000; i++) {

            long delay = policy.calculateDelayMs(1);

            assertTrue(delay >= 4000L);
            assertTrue(delay <= 6000L);
        }

        System.out.println(
            "Jitter bounds: VERIFIED"
        );
    }

    @Test
    void shouldNeverExceedMaximumDelayWithJitter() {

        policy.jitter = 0.2;

        for (int i = 0; i < 1000; i++) {

            long delay = policy.calculateDelayMs(100);

            assertTrue(delay >= 240000L);
            assertTrue(delay <= 300000L);
        }

        System.out.println(
            "Maximum delay with jitter: VERIFIED"
        );
    }

    @Test
    void shouldNeverReturnZeroOrNegativeDelay() {

        policy.initialDelayMs = 1;
        policy.maxDelayMs = 100;
        policy.jitter = 1.0;

        for (int i = 0; i < 1000; i++) {

            long delay = policy.calculateDelayMs(1);

            assertTrue(delay >= 1L);
            assertTrue(delay <= 2L);
        }
    }

    @Test
    void shouldSupportConstantDelay() {

        policy.multiplier = 1.0;

        assertEquals(5000L, policy.calculateDelayMs(1));
        assertEquals(5000L, policy.calculateDelayMs(10));
        assertEquals(5000L, policy.calculateDelayMs(100));
        assertEquals(
            5000L,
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
    void shouldRejectInvalidInitialDelay() {

        for (long invalid : new long[] {0L, -1L}) {

            policy.initialDelayMs = invalid;

            assertThrows(
                IllegalStateException.class,
                () -> policy.calculateDelayMs(1)
            );
        }
    }

    @Test
    void shouldRejectMaximumBelowInitialDelay() {

        policy.maxDelayMs = 4999L;

        assertThrows(
            IllegalStateException.class,
            () -> policy.calculateDelayMs(1)
        );
    }

    @Test
    void shouldRejectMultiplierBelowOne() {

        for (double invalid :
                new double[] {0.0, -1.0, 0.5}) {

            policy.multiplier = invalid;

            assertThrows(
                IllegalStateException.class,
                () -> policy.calculateDelayMs(1)
            );
        }
    }

    @Test
    void shouldRejectNonFiniteMultiplier() {

        for (double invalid : new double[] {
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY
        }) {

            policy.multiplier = invalid;

            assertThrows(
                IllegalStateException.class,
                () -> policy.calculateDelayMs(1)
            );
        }
    }

    @Test
    void shouldRejectJitterOutsideValidRange() {

        for (double invalid :
                new double[] {-0.1, 1.1}) {

            policy.jitter = invalid;

            assertThrows(
                IllegalStateException.class,
                () -> policy.calculateDelayMs(1)
            );
        }
    }

    @Test
    void shouldRejectNonFiniteJitter() {

        for (double invalid : new double[] {
                Double.NaN,
                Double.POSITIVE_INFINITY,
                Double.NEGATIVE_INFINITY
        }) {

            policy.jitter = invalid;

            assertThrows(
                IllegalStateException.class,
                () -> policy.calculateDelayMs(1)
            );
        }

        System.out.println(
            "Retry configuration validation: VERIFIED"
        );
    }
}

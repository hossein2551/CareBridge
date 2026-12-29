package se.carebridge.audit.messaging;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class AuditDeliveryPolicyTest {

    private AuditDeliveryPolicy policy;

    @BeforeEach
    void setUp() {

        policy = new AuditDeliveryPolicy();
    }

    @Test
    void shouldAcknowledgeCreatedEvent() {

        assertEquals(
            AuditDeliveryPolicy.Action.ACKNOWLEDGE,
            policy.decide(
                AuditMessageHandler.Outcome.CREATED
            )
        );
    }

    @Test
    void shouldAcknowledgeDuplicateEvent() {

        assertEquals(
            AuditDeliveryPolicy.Action.ACKNOWLEDGE,
            policy.decide(
                AuditMessageHandler.Outcome.DUPLICATE
            )
        );
    }

    @Test
    void shouldPauseAfterPermanentFailure() {

        assertEquals(
            AuditDeliveryPolicy.Action
                .DEAD_LETTER_PERMANENT_FAILURE,
            policy.decide(
                AuditMessageHandler.Outcome
                    .PERMANENT_FAILURE
            )
        );

        System.out.println(
            "Permanent failure acknowledgement protection: VERIFIED"
        );
    }

    @Test
    void shouldPauseWhenRetryIsRequired() {

        assertEquals(
            AuditDeliveryPolicy.Action.PAUSE_FOR_RETRY,
            policy.decide(
                AuditMessageHandler.Outcome.RETRY_REQUIRED
            )
        );

        System.out.println(
            "Retry acknowledgement protection: VERIFIED"
        );
    }

    @Test
    void shouldRejectNullOutcome() {

        IllegalArgumentException failure = assertThrows(
            IllegalArgumentException.class,
            () -> policy.decide(null)
        );

        assertEquals(
            "Audit message outcome is required",
            failure.getMessage()
        );
    }
}

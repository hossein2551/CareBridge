package se.carebridge.notification.messaging;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static se.carebridge.notification.messaging.NotificationMessageHandler.Outcome.*;
import static se.carebridge.notification.messaging.NotificationDeliveryPolicy.Action.*;

class NotificationDeliveryPolicyTest {

    private final NotificationDeliveryPolicy policy =
        new NotificationDeliveryPolicy();

    @Test
    void shouldAcknowledgeCreatedEvent() {

        assertEquals(
            ACKNOWLEDGE,
            policy.decide(CREATED)
        );
    }

    @Test
    void shouldAcknowledgeDuplicateEvent() {

        assertEquals(
            ACKNOWLEDGE,
            policy.decide(DUPLICATE)
        );
    }

    @Test
    void shouldPauseAfterPermanentFailure() {

        assertEquals(
            DEAD_LETTER_PERMANENT_FAILURE,
            policy.decide(PERMANENT_FAILURE)
        );
    }

    @Test
    void shouldPauseWhenRetryIsRequired() {

        assertEquals(
            PAUSE_FOR_RETRY,
            policy.decide(RETRY_REQUIRED)
        );
    }

    @Test
    void shouldRejectMissingOutcome() {

        assertThrows(
            NullPointerException.class,
            () -> policy.decide(null)
        );
    }
}

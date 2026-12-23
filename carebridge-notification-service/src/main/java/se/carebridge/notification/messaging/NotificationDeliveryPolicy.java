package se.carebridge.notification.messaging;

import jakarta.enterprise.context.ApplicationScoped;

import java.util.Objects;

import se.carebridge.notification.messaging.NotificationMessageHandler.Outcome;

@ApplicationScoped
public class NotificationDeliveryPolicy {

    public enum Action {
        ACKNOWLEDGE,
        DEAD_LETTER_PERMANENT_FAILURE,
        PAUSE_FOR_RETRY
    }

    public Action decide(Outcome outcome) {

        Objects.requireNonNull(
            outcome,
            "Message outcome is required"
        );

        return switch (outcome) {

            case CREATED, DUPLICATE ->
                Action.ACKNOWLEDGE;

            case PERMANENT_FAILURE ->
                Action.DEAD_LETTER_PERMANENT_FAILURE;

            case RETRY_REQUIRED ->
                Action.PAUSE_FOR_RETRY;
        };
    }
}

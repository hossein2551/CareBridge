package se.carebridge.audit.messaging;

import jakarta.enterprise.context.ApplicationScoped;

@ApplicationScoped
public class AuditDeliveryPolicy {

    public enum Action {

        ACKNOWLEDGE,

        DEAD_LETTER_PERMANENT_FAILURE,

        PAUSE_FOR_RETRY
    }

    public Action decide(
            AuditMessageHandler.Outcome outcome) {

        if (outcome == null) {

            throw new IllegalArgumentException(
                "Audit message outcome is required"
            );
        }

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

package se.carebridge.outbox;

public enum OutboxPublishResult {

    PUBLISHED,
    NO_EVENT,
    RETRY_SCHEDULED,
    PERMANENT_FAILURE
}

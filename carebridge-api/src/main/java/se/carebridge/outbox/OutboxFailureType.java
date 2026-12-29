package se.carebridge.outbox;

public enum OutboxFailureType {

    TRANSIENT,
    PERMANENT,
    INTERRUPTED,
    UNEXPECTED
}

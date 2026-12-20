package se.carebridge.audit.messaging;

public enum AuditConsumerState {

    STOPPED,

    RUNNING,

    RETRY_WAIT,

    PERMANENT_FAILURE,

    SHUTDOWN
}

package se.carebridge.notification.messaging;

public enum NotificationConsumerState {

    STOPPED,
    RUNNING,
    RETRY_WAIT,
    PERMANENT_FAILURE,
    SHUTDOWN
}
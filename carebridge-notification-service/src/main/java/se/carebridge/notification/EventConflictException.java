package se.carebridge.notification;

public class EventConflictException extends RuntimeException {

    public EventConflictException(String message) {
        super(message);
    }
}

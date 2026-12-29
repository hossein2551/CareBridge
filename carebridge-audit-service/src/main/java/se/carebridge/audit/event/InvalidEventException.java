package se.carebridge.audit.event;

public class InvalidEventException extends RuntimeException {

    public InvalidEventException(String message) {
        super(message);
    }

    public InvalidEventException(
            String message,
            Throwable cause) {
        super(message, cause);
    }
}

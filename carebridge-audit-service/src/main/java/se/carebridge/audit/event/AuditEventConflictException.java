package se.carebridge.audit.event;

public class AuditEventConflictException
        extends RuntimeException {

    public AuditEventConflictException(String message) {
        super(message);
    }

    public AuditEventConflictException(
            String message,
            Throwable cause) {
        super(message, cause);
    }
}

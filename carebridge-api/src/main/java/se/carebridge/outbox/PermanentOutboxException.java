package se.carebridge.outbox;

public class PermanentOutboxException
        extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public PermanentOutboxException(String message) {

        super(message);
    }
}

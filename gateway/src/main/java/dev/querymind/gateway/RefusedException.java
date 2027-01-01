package dev.querymind.gateway;

/** Thrown when a query must not run. The message is safe to show to the caller. */
public class RefusedException extends RuntimeException {

    private final RefusalReason reason;

    public RefusedException(RefusalReason reason, String message) {
        super(message);
        this.reason = reason;
    }

    public RefusalReason reason() {
        return reason;
    }
}

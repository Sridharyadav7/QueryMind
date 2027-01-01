package dev.querymind.gateway;

/** Thrown when an allowed query didn't finish. The message is safe to show to the caller. */
public class QueryFailedException extends RuntimeException {

    public enum Failure {
        BUSY, TIMED_OUT, TOO_LARGE, DATABASE_DOWN, DATABASE_ERROR
    }

    private final Failure failure;

    public QueryFailedException(Failure failure, String message) {
        super(message);
        this.failure = failure;
    }

    public Failure failure() {
        return failure;
    }
}

package com.dynastywindow.provider.http;

/** A failed call to an upstream API. {@code retryable} is true for timeouts, connection errors, 429 and 5xx. */
public class UpstreamException extends RuntimeException {

    private final boolean retryable;

    public UpstreamException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    public boolean retryable() {
        return retryable;
    }
}

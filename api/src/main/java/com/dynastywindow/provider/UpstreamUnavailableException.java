package com.dynastywindow.provider;

/** The upstream source couldn't be reached (after retries) and there's no cached copy to fall back on. */
public class UpstreamUnavailableException extends RuntimeException {

    private final String source;

    public UpstreamUnavailableException(String source, String message, Throwable cause) {
        super(message, cause);
        this.source = source;
    }

    public String source() {
        return source;
    }
}

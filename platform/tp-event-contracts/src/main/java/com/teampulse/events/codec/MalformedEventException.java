package com.teampulse.events.codec;

/**
 * A message could not be decoded into a TeamPulse event. Consumers let it fail so that SQS retries
 * it and eventually moves it to the DLQ, where an operator can inspect it (ADR-015).
 */
public class MalformedEventException extends RuntimeException {

    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }

    public MalformedEventException(String message) {
        super(message);
    }
}

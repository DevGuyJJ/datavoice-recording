package com.datavoice.messaging;

/** The message body could not be parsed at all (poison message). */
public class MalformedEventException extends RuntimeException {
    public MalformedEventException(String message, Throwable cause) {
        super(message, cause);
    }
}

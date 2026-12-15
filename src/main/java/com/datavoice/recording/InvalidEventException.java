package com.datavoice.recording;

/** The event is well-formed JSON but can never be applied (bad type, stop before start, device mismatch...). */
public class InvalidEventException extends RuntimeException {
    public InvalidEventException(String message) {
        super(message);
    }
}

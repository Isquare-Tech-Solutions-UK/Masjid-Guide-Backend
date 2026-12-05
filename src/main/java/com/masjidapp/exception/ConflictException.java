package com.masjidapp.exception;

/** The request clashes with existing data (for example a slug already in use). Answered with 409. */
public class ConflictException extends RuntimeException {
    public ConflictException(String message) {
        super(message);
    }
}

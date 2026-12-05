package com.masjidapp.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.Map;

@ResponseStatus(HttpStatus.UNAUTHORIZED)
public class InvalidCredentialsException extends RuntimeException {

    /** Optional extra fields for the error body, such as {@code attemptsLeft}. */
    private final transient Map<String, ?> details;

    public InvalidCredentialsException(String message) {
        this(message, (Map<String, ?>) null);
    }

    public InvalidCredentialsException(String message, Map<String, ?> details) {
        super(message);
        this.details = details;
    }

    public InvalidCredentialsException(String message, Throwable cause) {
        super(message, cause);
        this.details = null;
    }

    public Map<String, ?> getDetails() {
        return details;
    }

}

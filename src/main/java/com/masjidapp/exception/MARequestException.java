package com.masjidapp.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.BAD_REQUEST)
public class MARequestException extends RuntimeException {

    /** The request field the message is about, e.g. "secretKey"; null when it's about the whole request. */
    private final String field;

    public MARequestException(String message) {
        super(message);
        this.field = null;
    }

    /** A message about one field, sent back under {@code error.details.<field>} so the form can show it there. */
    public static MARequestException forField(String field, String message) {
        return new MARequestException(message, field);
    }

    private MARequestException(String message, String field) {
        super(message);
        this.field = field;
    }

    public String getField() {
        return field;
    }

    public MARequestException(String message, Throwable cause) {
        super(message, cause);
        this.field = null;
    }

}

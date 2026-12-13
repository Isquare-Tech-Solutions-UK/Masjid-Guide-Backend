package com.masjidapp.exception;

/**
 * An emailed link that can't be used (MG-228, MG-231, MG-233), with a code the
 * screen shows its own state for: LINK_INVALID (unknown or cancelled) or
 * LINK_USED (already used). An expired link is a {@link TokenExpiredException}.
 * Answered with 400.
 */
public class LinkException extends RuntimeException {

    public static final String INVALID = "LINK_INVALID";
    public static final String USED = "LINK_USED";

    private final String code;

    public LinkException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}

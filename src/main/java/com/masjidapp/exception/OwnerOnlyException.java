package com.masjidapp.exception;

/** The signed-in admin isn't an owner of this masjid (403 OWNER_ONLY). */
public class OwnerOnlyException extends RuntimeException {
    public OwnerOnlyException(String message) {
        super(message);
    }
}

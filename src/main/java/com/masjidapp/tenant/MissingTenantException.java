package com.masjidapp.tenant;

/** Thrown when masjid-owned data is touched with no masjid for the request. */
public class MissingTenantException extends RuntimeException {
    public MissingTenantException(String message) {
        super(message);
    }
}

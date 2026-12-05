package com.masjidapp.exception;

import java.time.Instant;

/**
 * Sign-in is paused after too many wrong passwords. Answered as 423 with
 * code ACCOUNT_LOCKED and {@code details.lockedUntil}, so the console can say
 * when the admin can try again.
 */
public class AccountLockedException extends RuntimeException {

    private final transient Instant lockedUntil;

    public AccountLockedException(Instant lockedUntil) {
        super("Sign-in is paused after too many wrong tries. Please try again later.");
        this.lockedUntil = lockedUntil;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }
}

package com.masjidapp.account;

import com.masjidapp.exception.MARequestException;

/** The one password rule for admins (MG-228): 8 or more characters with at least one number. */
public final class PasswordPolicy {

    public static final String RULE = "Use 8 or more characters with at least one number";

    private PasswordPolicy() {
    }

    public static boolean isStrongEnough(String password) {
        return password != null && password.length() >= 8 && password.chars().anyMatch(Character::isDigit);
    }

    /** Refuses a weak password as an error on {@code field}. */
    public static void require(String field, String password) {
        if (!isStrongEnough(password)) {
            throw MARequestException.forField(field, RULE);
        }
    }
}

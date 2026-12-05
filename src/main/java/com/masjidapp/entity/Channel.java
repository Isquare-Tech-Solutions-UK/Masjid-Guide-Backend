package com.masjidapp.entity;

import java.util.Locale;

/** Where members see an event or announcement. */
public enum Channel {
    APP, WEBSITE, TV;

    /** {@code app}, {@code website} or {@code tv}; nothing means the app. */
    public static Channel parse(String value) {
        if (value == null || value.isBlank()) {
            return APP;
        }
        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("channel must be app, website or tv");
        }
    }
}

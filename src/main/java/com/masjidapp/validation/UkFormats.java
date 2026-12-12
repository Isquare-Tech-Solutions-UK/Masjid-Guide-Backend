package com.masjidapp.validation;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * The one rule for UK phone numbers and postcodes, used by onboarding (console and
 * admin), My Masjid, the admin's own mobile and Book a call. The front ends check
 * the same patterns (see each app's {@code lib/uk-formats.ts}).
 */
public final class UkFormats {

    /** Spaces, dashes, dots and brackets people type between digits. */
    private static final Pattern PHONE_SEPARATORS = Pattern.compile("[\\s().-]");

    /** 0 then 9 or 10 digits, or the same after +44 / 0044 (without the 0). */
    private static final Pattern UK_PHONE = Pattern.compile("^(?:0|\\+44|0044)[1-9]\\d{8,9}$");

    /** The UK postcode shapes (A9 9AA, A99 9AA, A9A 9AA, AA9 9AA, AA99 9AA, AA9A 9AA) and GIR 0AA. */
    private static final Pattern UK_POSTCODE =
            Pattern.compile("^(?:GIR ?0AA|[A-Z]{1,2}\\d[A-Z\\d]? ?\\d[A-Z]{2})$");

    public static final String PHONE_MESSAGE = "Enter a UK phone number, e.g. 020 7946 0000 or 07700 900123";
    public static final String POSTCODE_MESSAGE = "Enter a UK postcode, e.g. SW1A 1AA";

    private UkFormats() {
    }

    public static boolean isPhone(String value) {
        if (value == null || value.isBlank()) return true;
        String digits = PHONE_SEPARATORS.matcher(value.trim()).replaceAll("");
        return UK_PHONE.matcher(digits).matches();
    }

    public static boolean isPostcode(String value) {
        if (value == null || value.isBlank()) return true;
        return UK_POSTCODE.matcher(value.trim().toUpperCase(Locale.UK).replaceAll("\\s+", " ")).matches();
    }

    /** Trimmed with single spaces; null when blank. Call after {@link #isPhone}. */
    public static String normalizePhone(String value) {
        if (value == null || value.isBlank()) return null;
        return value.trim().replaceAll("\\s+", " ");
    }

    /** Upper case with one space before the last three characters ("sw1a1aa" → "SW1A 1AA"); null when blank. */
    public static String normalizePostcode(String value) {
        if (value == null || value.isBlank()) return null;
        String compact = value.replaceAll("\\s+", "").toUpperCase(Locale.UK);
        return compact.length() > 3 ? compact.substring(0, compact.length() - 3) + " " + compact.substring(compact.length() - 3) : compact;
    }
}

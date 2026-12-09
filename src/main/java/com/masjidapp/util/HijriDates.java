package com.masjidapp.util;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.chrono.HijrahDate;
import java.time.temporal.ChronoField;

/**
 * The Hijri date for a Gregorian date, from the JDK's Umm al-Qura calendar.
 *
 * Masjids may leave the Hijri date out of their timetable (it is optional in
 * the CSV and in manual entry). The app and the TV show one for every day, so
 * the member API falls back to this one instead of sending none.
 */
public final class HijriDates {

    private static final String[] MONTHS = {
            "Muharram", "Safar", "Rabi I", "Rabi II", "Jumada I", "Jumada II",
            "Rajab", "Sha'ban", "Ramadan", "Shawwal", "Dhu al-Qi'dah", "Dhu al-Hijjah",
    };

    private HijriDates() {
    }

    /** Such as "26 Jumada II 1448"; null when the date is outside the calendar's range. */
    public static String format(LocalDate date) {
        if (date == null) {
            return null;
        }
        try {
            HijrahDate hijri = HijrahDate.from(date);
            int day = hijri.get(ChronoField.DAY_OF_MONTH);
            int month = hijri.get(ChronoField.MONTH_OF_YEAR);
            int year = hijri.get(ChronoField.YEAR);
            return day + " " + MONTHS[month - 1] + " " + year;
        } catch (DateTimeException e) {
            return null;
        }
    }
}

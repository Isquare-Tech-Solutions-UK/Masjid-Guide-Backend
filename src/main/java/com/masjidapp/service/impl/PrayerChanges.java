package com.masjidapp.service.impl;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Words for what changed between two versions of a day's prayer times. */
final class PrayerChanges {

    private static final String[] PRAYERS = {"fajr", "sunrise", "zuhr", "asr", "maghrib", "isha"};
    private static final String[] LABELS = {"Fajr", "Sunrise", "Zuhr", "Asr", "Maghrib", "Isha"};

    private PrayerChanges() {
    }

    /** One phrase per changed time, Jama'ah first: "Asr Jama'ah", then its new time after " is now ". */
    static List<String> describe(JsonNode before, JsonNode after) {
        List<String> out = new ArrayList<>();
        if (after == null) {
            return out;
        }
        for (int i = 0; i < PRAYERS.length; i++) {
            String jamaah = text(after, PRAYERS[i], "jamah");
            if (jamaah != null && !Objects.equals(jamaah, text(before, PRAYERS[i], "jamah"))) {
                out.add(LABELS[i] + " Jama'ah " + "is now " + jamaah);
            }
            String begins = text(after, PRAYERS[i], "athan");
            if (begins != null && !Objects.equals(begins, text(before, PRAYERS[i], "athan"))) {
                out.add(LABELS[i] + (i == 1 ? "" : " begins") + " is now " + begins);
            }
        }
        return out;
    }

    /** "Asr Jama'ah today is now 16:45" or, for several, "Asr Jama'ah is now 16:45 and Isha Jama'ah is now 20:00 today". */
    static String sentence(List<String> changes, String when) {
        if (changes.size() == 1) {
            return changes.get(0).replaceFirst(" is now ", " " + when + " is now ") + ".";
        }
        List<String> shown = changes.size() > 3 ? changes.subList(0, 3) : changes;
        String joined = String.join(", ", shown.subList(0, shown.size() - 1)) + " and " + shown.get(shown.size() - 1);
        String more = changes.size() > shown.size() ? ", with other changes" : "";
        return capitalise(when) + ": " + joined + more + ".";
    }

    private static String capitalise(String s) {
        return s.isEmpty() ? s : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String text(JsonNode prayers, String prayer, String field) {
        if (prayers == null) {
            return null;
        }
        JsonNode value = prayers.path(prayer).path(field);
        return value.isTextual() && !value.asText().isBlank() ? value.asText() : null;
    }
}

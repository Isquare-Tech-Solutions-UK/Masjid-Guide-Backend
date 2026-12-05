package com.masjidapp.jumuah;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks a list of Jumu'ah slots: [{"khutbah":"13:00","jamah":"13:30","label":"English"}].
 * Jama'ah is required; khutbah and label are optional. Returns them tidied (HH:mm,
 * earliest first) or throws IllegalArgumentException, which answers 400.
 */
public final class JumuahSlots {

    public static final int MAX_SLOTS = 5;
    public static final int MAX_LABEL = 40;

    private static final Pattern TIME = Pattern.compile("(\\d{1,2}):(\\d{2})");

    private JumuahSlots() {
    }

    /** Null or an empty list means "none" and gives null. */
    public static ArrayNode normalise(JsonNode raw) {
        if (raw == null || raw.isNull() || (raw.isArray() && raw.isEmpty())) {
            return null;
        }
        if (!raw.isArray()) {
            throw new IllegalArgumentException("Jumu'ah times must be a list of {khutbah, jamah, label}");
        }
        if (raw.size() > MAX_SLOTS) {
            throw new IllegalArgumentException("At most " + MAX_SLOTS + " Jumu'ah times");
        }
        List<ObjectNode> slots = new ArrayList<>();
        Set<LocalTime> seen = new HashSet<>();
        int n = 0;
        for (JsonNode item : raw) {
            n++;
            String name = "Jumu'ah " + n;
            if (!item.isObject()) {
                throw new IllegalArgumentException(name + " must be {khutbah, jamah, label}");
            }
            LocalTime jamah = time(item.get("jamah"), name + " Jama'ah", true);
            // "begins" is what the console has sent so far; it means the khutbah time.
            JsonNode rawKhutbah = item.hasNonNull("khutbah") ? item.get("khutbah") : item.get("begins");
            LocalTime khutbah = time(rawKhutbah, name + " khutbah", false);
            if (khutbah != null && khutbah.isAfter(jamah)) {
                throw new IllegalArgumentException(name + " khutbah " + khutbah + " is after its Jama'ah " + jamah);
            }
            if (!seen.add(jamah)) {
                throw new IllegalArgumentException("Two Jumu'ah times have the same Jama'ah, " + jamah);
            }
            ObjectNode slot = JsonNodeFactory.instance.objectNode();
            if (khutbah != null) {
                slot.put("khutbah", khutbah.toString());
            }
            slot.put("jamah", jamah.toString());
            JsonNode label = item.get("label");
            if (label != null && !label.isNull() && !label.asText().isBlank()) {
                String text = label.asText().trim();
                if (text.length() > MAX_LABEL) {
                    throw new IllegalArgumentException(name + " label is longer than " + MAX_LABEL + " characters");
                }
                slot.put("label", text);
            }
            slots.add(slot);
        }
        slots.sort(Comparator.comparing(s -> s.get("jamah").asText()));
        ArrayNode out = JsonNodeFactory.instance.arrayNode();
        slots.forEach(out::add);
        return out;
    }

    private static LocalTime time(JsonNode node, String label, boolean required) {
        if (node == null || node.isNull() || node.asText().isBlank()) {
            if (required) {
                throw new IllegalArgumentException(label + " is missing");
            }
            return null;
        }
        Matcher m = TIME.matcher(node.asText().trim());
        if (m.matches()) {
            int hour = Integer.parseInt(m.group(1));
            int minute = Integer.parseInt(m.group(2));
            if (hour <= 23 && minute <= 59) {
                return LocalTime.of(hour, minute);
            }
        }
        throw new IllegalArgumentException(label + " \"" + node.asText() + "\" is not a 24-hour time like 13:30");
    }
}

package com.masjidapp.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.tenant.CurrentMasjid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A masjid's event types: the labels an event can carry and the app's filter
 * chips. At most {@link #MAX_TYPES}, each at most {@link #MAX_LENGTH} characters,
 * no two the same (ignoring case).
 */
@Service
@RequiredArgsConstructor
public class EventTypeService {

    public static final int MAX_TYPES = 10;
    public static final int MAX_LENGTH = 20;
    public static final List<String> DEFAULTS = List.of("Talk", "Class", "Halaqah", "Youth", "Sisters", "Community", "Other");

    private final CurrentMasjid currentMasjid;
    private final MasjidRepository masjidRepository;

    @Transactional(readOnly = true)
    public List<String> list() {
        return read(currentMasjid.get().getEventTypes());
    }

    /** Replaces the list. Blank entries are dropped; an empty list goes back to the defaults. */
    @Transactional
    public List<String> replace(List<String> types) {
        List<String> clean = new ArrayList<>();
        for (String raw : types == null ? List.<String>of() : types) {
            String type = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
            if (type.isEmpty()) {
                continue;
            }
            if (type.length() > MAX_LENGTH) {
                throw new IllegalArgumentException("\"" + type + "\" is longer than " + MAX_LENGTH + " characters.");
            }
            if (contains(clean, type)) {
                throw new IllegalArgumentException("\"" + type + "\" is in the list twice.");
            }
            clean.add(type);
        }
        if (clean.size() > MAX_TYPES) {
            throw new IllegalArgumentException("At most " + MAX_TYPES + " event types.");
        }
        Masjid masjid = currentMasjid.get();
        masjid.setEventTypes(clean.isEmpty() ? null : write(clean));
        masjidRepository.save(masjid);
        return clean.isEmpty() ? DEFAULTS : clean;
    }

    /** Adds one type at the end (the "+ Add" in the event form). A type already there is left as it is. */
    @Transactional
    public List<String> add(String raw) {
        List<String> types = new ArrayList<>(list());
        String type = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (type.isEmpty() || contains(types, type)) {
            return types;
        }
        if (types.size() >= MAX_TYPES) {
            throw new IllegalArgumentException("Type limit reached: at most " + MAX_TYPES + " event types. Manage them in My Masjid.");
        }
        types.add(type);
        return replace(types);
    }

    /** The saved spelling of a type, adding it to the list when it is new; null for none. */
    @Transactional
    public String resolve(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String type = raw.trim().replaceAll("\\s+", " ");
        List<String> types = add(type);
        return types.stream().filter(t -> t.equalsIgnoreCase(type)).findFirst().orElse(type);
    }

    private static boolean contains(List<String> list, String type) {
        String key = type.toLowerCase(Locale.ROOT);
        return list.stream().anyMatch(t -> t.toLowerCase(Locale.ROOT).equals(key));
    }

    private static List<String> read(JsonNode node) {
        if (node == null || !node.isArray() || node.isEmpty()) {
            return DEFAULTS;
        }
        List<String> out = new ArrayList<>();
        node.forEach(n -> {
            if (n.isTextual() && !n.asText().isBlank()) {
                out.add(n.asText());
            }
        });
        return out.isEmpty() ? DEFAULTS : out;
    }

    private static JsonNode write(List<String> types) {
        ArrayNode array = JsonNodeFactory.instance.arrayNode();
        types.forEach(array::add);
        return array;
    }
}

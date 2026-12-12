package com.masjidapp.quicksettings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.masjidapp.entity.AppMetaData;
import com.masjidapp.entity.CampaignStatus;
import com.masjidapp.entity.EventStatus;
import com.masjidapp.entity.Masjid;
import com.masjidapp.events.EventTypeService;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.repository.AppMetaDataRepository;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.tenant.CurrentMasjid;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Event types and campaign categories (Figma 10.01). Changes save straight
 * away. Switching one off keeps it on old events and campaigns but stops it
 * being offered; a type with upcoming events, or a category with live
 * campaigns, can't be switched off. Renaming one renames it everywhere.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class QuickSettingsService {

    public static final String CAMPAIGN_MODULE = "campaign_module";
    public static final int MAX_CATEGORIES = 6;
    public static final int MAX_CATEGORY_LENGTH = 40;
    /** A masjid starts with these; they can be renamed, switched off or added to. */
    public static final List<String> DEFAULT_CATEGORIES = List.of("Masjid development", "Education & Da'wah",
            "Charity & welfare", "Help a brother or sister");

    private final CurrentMasjid currentMasjid;
    private final MasjidRepository masjidRepository;
    private final EventTypeService eventTypeService;
    private final AppMetaDataRepository metaDataRepository;
    private final EntityManager em;

    @Transactional
    public QuickSettings get() {
        ensureDefaultCategories();
        Masjid masjid = currentMasjid.get();
        Set<String> hidden = lower(read(masjid.getHiddenEventTypes()));
        Map<String, Long> upcoming = upcomingByType();
        List<QuickSettings.EventType> types = eventTypeService.list().stream()
                .map(t -> new QuickSettings.EventType(t, !hidden.contains(key(t)), upcoming.getOrDefault(key(t), 0L)))
                .toList();

        Map<String, long[]> counts = campaignCounts();
        List<QuickSettings.Category> categories = categories().stream()
                .map(c -> {
                    long[] n = counts.getOrDefault(key(c.getValue()), new long[2]);
                    return new QuickSettings.Category(c.getValue(), c.isEnabled(), n[0], n[1]);
                })
                .toList();
        return new QuickSettings(types, EventTypeService.MAX_TYPES, categories, MAX_CATEGORIES);
    }

    // ── Event types ──

    @Transactional
    public QuickSettings addEventType(String name) {
        String type = clean(name);
        List<String> types = eventTypeService.list();
        if (types.stream().anyMatch(t -> key(t).equals(key(type)))) {
            throw MARequestException.forField("name", "“" + type + "” is already on the list");
        }
        if (types.size() >= EventTypeService.MAX_TYPES) {
            throw MARequestException.forField("name", "You can have up to " + EventTypeService.MAX_TYPES + " event types. Rename or switch off one you don’t use.");
        }
        if (type.length() > EventTypeService.MAX_LENGTH) {
            throw MARequestException.forField("name", "Keep it to " + EventTypeService.MAX_LENGTH + " characters");
        }
        eventTypeService.add(type);
        log.info("Event type added: {}", type);
        return get();
    }

    @Transactional
    public QuickSettings changeEventType(QuickSettingsRequests.Change change) {
        List<String> types = new ArrayList<>(eventTypeService.list());
        int at = indexOf(types, change.name());
        if (at < 0) {
            throw MARequestException.forField("name", "That event type isn’t on the list any more");
        }
        String old = types.get(at);
        Masjid masjid = currentMasjid.get();
        Set<String> hidden = new LinkedHashSet<>(read(masjid.getHiddenEventTypes()));

        if (change.newName() != null && !change.newName().trim().equals(old)) {
            String renamed = clean(change.newName());
            if (renamed.length() > EventTypeService.MAX_LENGTH) {
                throw MARequestException.forField("newName", "Keep it to " + EventTypeService.MAX_LENGTH + " characters");
            }
            int other = indexOf(types, renamed);
            if (other >= 0 && other != at) {
                throw MARequestException.forField("newName", "“" + renamed + "” is already on the list");
            }
            types.set(at, renamed);
            eventTypeService.replace(types);
            int moved = em.createQuery("UPDATE Event e SET e.eventType = :to WHERE e.eventType = :from")
                    .setParameter("to", renamed).setParameter("from", old).executeUpdate();
            String was = old;
            if (hidden.removeIf(h -> key(h).equals(key(was)))) {
                hidden.add(renamed);
            }
            log.info("Event type renamed: {} → {} ({} events)", old, renamed, moved);
            old = renamed;
        }

        if (change.on() != null) {
            String type = old;
            if (!change.on()) {
                long upcoming = upcomingByType().getOrDefault(key(type), 0L);
                if (upcoming > 0) {
                    throw MARequestException.forField("on", "“" + type + "” has " + upcoming + " upcoming "
                            + (upcoming == 1 ? "event" : "events") + ". Change their type first, or wait until they’re over.");
                }
                hidden.add(type);
            } else {
                hidden.removeIf(h -> key(h).equals(key(type)));
            }
        }
        masjid = currentMasjid.get();
        masjid.setHiddenEventTypes(hidden.isEmpty() ? null : write(hidden));
        masjidRepository.save(masjid);
        return get();
    }

    /** Event types offered in the event form and the filters: the list without the ones switched off. */
    @Transactional(readOnly = true)
    public List<String> activeEventTypes() {
        Set<String> hidden = lower(read(currentMasjid.get().getHiddenEventTypes()));
        return eventTypeService.list().stream().filter(t -> !hidden.contains(key(t))).toList();
    }

    // ── Campaign categories ──

    @Transactional
    public QuickSettings addCategory(String name) {
        ensureDefaultCategories();
        String category = clean(name);
        if (category.length() > MAX_CATEGORY_LENGTH) {
            throw MARequestException.forField("name", "Keep it to " + MAX_CATEGORY_LENGTH + " characters");
        }
        if (metaDataRepository.existsByModuleNameIgnoreCaseAndValueIgnoreCase(CAMPAIGN_MODULE, category)) {
            throw MARequestException.forField("name", "“" + category + "” is already on the list");
        }
        if (categories().size() >= MAX_CATEGORIES) {
            throw MARequestException.forField("name", "You can have up to " + MAX_CATEGORIES + " categories. Rename or switch off one you don’t use.");
        }
        metaDataRepository.save(AppMetaData.builder().moduleName(CAMPAIGN_MODULE).value(category).build());
        log.info("Campaign category added: {}", category);
        return get();
    }

    @Transactional
    public QuickSettings changeCategory(QuickSettingsRequests.Change change) {
        AppMetaData row = categories().stream()
                .filter(c -> key(c.getValue()).equals(key(change.name().trim())))
                .findFirst()
                .orElseThrow(() -> MARequestException.forField("name", "That category isn’t on the list any more"));
        String old = row.getValue();

        if (change.newName() != null && !change.newName().trim().equals(old)) {
            String renamed = clean(change.newName());
            if (renamed.length() > MAX_CATEGORY_LENGTH) {
                throw MARequestException.forField("newName", "Keep it to " + MAX_CATEGORY_LENGTH + " characters");
            }
            if (!key(renamed).equals(key(old))
                    && metaDataRepository.existsByModuleNameIgnoreCaseAndValueIgnoreCase(CAMPAIGN_MODULE, renamed)) {
                throw MARequestException.forField("newName", "“" + renamed + "” is already on the list");
            }
            row.setValue(renamed);
            int moved = em.createQuery("UPDATE Campaign c SET c.category = :to WHERE c.category = :from")
                    .setParameter("to", renamed).setParameter("from", old).executeUpdate();
            log.info("Campaign category renamed: {} → {} ({} campaigns)", old, renamed, moved);
        }

        if (change.on() != null) {
            if (!change.on()) {
                long live = campaignCounts().getOrDefault(key(row.getValue()), new long[2])[1];
                if (live > 0) {
                    throw MARequestException.forField("on", "“" + row.getValue() + "” has " + live + " live "
                            + (live == 1 ? "campaign" : "campaigns") + ". End them or move them to another category first.");
                }
            }
            row.setEnabled(change.on());
        }
        metaDataRepository.save(row);
        return get();
    }

    // ── Helpers ──

    /** A masjid that has never had categories gets the defaults, saved so they can be changed. */
    private void ensureDefaultCategories() {
        if (metaDataRepository.findByModuleName(CAMPAIGN_MODULE).isEmpty()) {
            Instant at = Instant.now();
            for (int i = 0; i < DEFAULT_CATEGORIES.size(); i++) {
                AppMetaData row = AppMetaData.builder().moduleName(CAMPAIGN_MODULE).value(DEFAULT_CATEGORIES.get(i)).build();
                metaDataRepository.save(row);
                row.setCreatedAt(at.plusMillis(i));
            }
            metaDataRepository.flush();
        }
    }

    private List<AppMetaData> categories() {
        return metaDataRepository.findByModuleName(CAMPAIGN_MODULE).stream()
                .sorted((a, b) -> {
                    if (a.getCreatedAt() == null || b.getCreatedAt() == null) return 0;
                    return a.getCreatedAt().compareTo(b.getCreatedAt());
                })
                .toList();
    }

    private Map<String, Long> upcomingByType() {
        LocalDateTime now = LocalDateTime.now(currentMasjid.zone());
        List<Object[]> rows = em.createQuery(
                        "SELECT e.eventType, COUNT(e) FROM Event e WHERE e.eventType IS NOT NULL AND e.date >= :now "
                                + "AND e.status IN :statuses GROUP BY e.eventType", Object[].class)
                .setParameter("now", now)
                .setParameter("statuses", List.of(EventStatus.draft, EventStatus.published))
                .getResultList();
        Map<String, Long> out = new HashMap<>();
        rows.forEach(r -> out.merge(key((String) r[0]), (Long) r[1], Long::sum));
        return out;
    }

    /** By category (lower case): {campaigns not cancelled, live campaigns}. */
    private Map<String, long[]> campaignCounts() {
        List<Object[]> rows = em.createQuery(
                        "SELECT c.category, c.status, COUNT(c) FROM Campaign c WHERE c.category IS NOT NULL "
                                + "GROUP BY c.category, c.status", Object[].class)
                .getResultList();
        Map<String, long[]> out = new HashMap<>();
        for (Object[] r : rows) {
            CampaignStatus status = (CampaignStatus) r[1];
            long n = (Long) r[2];
            if (status == CampaignStatus.cancelled) continue;
            long[] c = out.computeIfAbsent(key((String) r[0]), k -> new long[2]);
            c[0] += n;
            if (status == CampaignStatus.active || status == CampaignStatus.paused) c[1] += n;
        }
        return out;
    }

    private static String clean(String raw) {
        String v = raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
        if (v.isEmpty()) {
            throw MARequestException.forField("name", "Enter a name");
        }
        return v;
    }

    private static int indexOf(List<String> list, String name) {
        String k = key(name.trim());
        for (int i = 0; i < list.size(); i++) {
            if (key(list.get(i)).equals(k)) return i;
        }
        return -1;
    }

    private static String key(String v) {
        return v == null ? "" : v.trim().toLowerCase(Locale.ROOT);
    }

    private static Set<String> lower(List<String> values) {
        Set<String> out = new LinkedHashSet<>();
        values.forEach(v -> out.add(key(v)));
        return out;
    }

    private static List<String> read(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node != null && node.isArray()) {
            node.forEach(n -> { if (n.isTextual()) out.add(n.asText()); });
        }
        return out;
    }

    private static JsonNode write(Set<String> values) {
        ArrayNode array = JsonNodeFactory.instance.arrayNode();
        values.forEach(array::add);
        return array;
    }
}

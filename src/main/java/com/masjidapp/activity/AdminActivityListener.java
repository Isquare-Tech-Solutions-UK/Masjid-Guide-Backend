package com.masjidapp.activity;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Announcement;
import com.masjidapp.entity.AppMetaData;
import com.masjidapp.entity.Campaign;
import com.masjidapp.entity.Event;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.entity.PrayerTime;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.event.service.spi.EventListenerRegistry;
import org.hibernate.event.spi.EventType;
import org.hibernate.event.spi.PostDeleteEvent;
import org.hibernate.event.spi.PostDeleteEventListener;
import org.hibernate.event.spi.PostInsertEvent;
import org.hibernate.event.spi.PostInsertEventListener;
import org.hibernate.event.spi.PostUpdateEvent;
import org.hibernate.event.spi.PostUpdateEventListener;
import org.hibernate.persister.entity.EntityPersister;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The masjid's activity log (MG-218, B10): every create, edit and delete a masjid admin makes to
 * what members see (prayer times, events, announcements, campaigns, categories, the masjid's
 * settings: details, Stripe, Pages, Screens) is written to {@code audit_logs}, whichever service
 * made it, so nothing is left out when a new screen is added. The MG Console shows these as
 * "Admin changes". Saves made by jobs or members (no signed-in admin), and by our own team
 * (the console logs those itself), are not logged here.
 *
 * <p>A prayer timetable upload saves a row a day; those are summed up in one line per request.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AdminActivityListener implements PostInsertEventListener, PostUpdateEventListener, PostDeleteEventListener {

    public static final String TYPE = "admin_change";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK);
    private static final String PRAYER_KEY = AdminActivityListener.class.getName() + ".prayer";

    private final EntityManagerFactory entityManagerFactory;
    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final ObjectProvider<AuthRequestContainer> authRequestContainer;

    @PostConstruct
    void register() {
        EventListenerRegistry registry = entityManagerFactory.unwrap(SessionFactoryImplementor.class)
                .getServiceRegistry().getService(EventListenerRegistry.class);
        registry.appendListeners(EventType.POST_INSERT, this);
        registry.appendListeners(EventType.POST_UPDATE, this);
        registry.appendListeners(EventType.POST_DELETE, this);
    }

    @Override
    public boolean requiresPostCommitHandling(EntityPersister persister) {
        return false;
    }

    @Override
    public void onPostInsert(PostInsertEvent event) {
        safely(() -> record(event.getEntity(), "CREATE", Set.of(), null, null, event.getPersister()));
    }

    @Override
    public void onPostUpdate(PostUpdateEvent event) {
        safely(() -> {
            Set<String> dirty = new LinkedHashSet<>();
            String[] names = event.getPersister().getPropertyNames();
            if (event.getDirtyProperties() != null) {
                for (int i : event.getDirtyProperties()) dirty.add(names[i]);
            }
            record(event.getEntity(), "UPDATE", dirty, event.getOldState(), event.getState(), event.getPersister());
        });
    }

    @Override
    public void onPostDelete(PostDeleteEvent event) {
        safely(() -> record(event.getEntity(), "DELETE", Set.of(), null, null, event.getPersister()));
    }

    /** The log is a record, never a reason for a save to fail. */
    private void safely(Runnable work) {
        try {
            work.run();
        } catch (RuntimeException ex) {
            log.warn("Could not write the activity log: {}", ex.getMessage());
        }
    }

    private void record(Object entity, String action, Set<String> dirty, Object[] oldState, Object[] state,
                        EntityPersister persister) {
        AdminUser admin = signedInAdmin();
        if (admin == null || admin.isPlatformStaff()) {
            return;
        }
        Entry entry = describe(entity, action, dirty, value(oldState, persister), value(state, persister));
        if (entry == null) {
            return;
        }
        if (entity instanceof PrayerTime p) {
            prayer(admin, entry, p, action);
            return;
        }
        insert(admin, entry, action);
    }

    record Entry(UUID masjidId, String entityType, UUID entityId, String summary) {
    }

    private interface Values {
        Object get(String property);
    }

    private static Values value(Object[] state, EntityPersister persister) {
        if (state == null) return p -> null;
        String[] names = persister.getPropertyNames();
        return p -> {
            for (int i = 0; i < names.length; i++) {
                if (names[i].equals(p)) return state[i];
            }
            return null;
        };
    }

    static Entry describe(Object entity, String action, Set<String> dirty, Values before, Values after) {
        if (entity instanceof Event e) {
            if ("UPDATE".equals(action) && dirty.equals(Set.of("reminderSentAt"))) return null;
            String verb = switch (action) {
                case "CREATE" -> e.getStatus() != null && "draft".equals(e.getStatus().name()) ? "Saved a draft event" : "Created the event";
                case "DELETE" -> "Deleted the event";
                default -> dirty.contains("isDeleted") && e.isDeleted() ? "Deleted the event"
                        : dirty.contains("status") && e.getStatus() != null && "published".equals(e.getStatus().name()) ? "Published the event"
                        : dirty.contains("status") && e.getStatus() != null && "cancelled".equals(e.getStatus().name()) ? "Cancelled the event"
                        : "Edited the event";
            };
            return new Entry(e.getMasjidId(), "Event", e.getId(), verb + " “" + e.getTitle() + "”");
        }
        if (entity instanceof Announcement a) {
            String verb = switch (action) {
                case "CREATE" -> "Created the announcement";
                case "DELETE" -> "Deleted the announcement";
                default -> dirty.contains("status") && a.getStatus() != null && "sent".equals(a.getStatus().name())
                        ? "Sent the announcement" : "Edited the announcement";
            };
            return new Entry(a.getMasjidId(), "Announcement", a.getId(), verb + " “" + a.getTitle() + "”");
        }
        if (entity instanceof Campaign c) {
            // Donations move the totals; that's not an admin's edit.
            if ("UPDATE".equals(action) && Set.of("raisedAmount", "donorCount", "updatedAt").containsAll(dirty)) return null;
            String verb = switch (action) {
                case "CREATE" -> "Created the campaign";
                case "DELETE" -> "Deleted the campaign";
                default -> dirty.contains("status") ? "Changed the status of the campaign" : "Edited the campaign";
            };
            return new Entry(c.getMasjidId(), "Campaign", c.getId(), verb + " “" + c.getTitle() + "”");
        }
        if (entity instanceof AppMetaData m) {
            String what = "campaign_module".equals(m.getModuleName()) ? "campaign category" : "setting";
            String verb = switch (action) {
                case "CREATE" -> "Added the " + what;
                case "DELETE" -> "Removed the " + what;
                default -> dirty.contains("enabled") ? (m.isEnabled() ? "Switched on the " : "Switched off the ") + what
                        : "Renamed the " + what;
            };
            return new Entry(m.getMasjidId(), "AppMetaData", m.getId(), verb + " “" + m.getValue() + "”");
        }
        if (entity instanceof PrayerTime p) {
            return new Entry(p.getMasjidId(), "PrayerTime", p.getId(), null);
        }
        if (entity instanceof MasjidSettings s) {
            if (!"UPDATE".equals(action)) return null;
            List<String> parts = new ArrayList<>();
            // Stripe Connect logs its own connect/disconnect (STRIPE_CONNECTED); this covers the older raw keys.
            if (dirty.contains("stripeSecretKey")) {
                parts.add(s.getStripeSecretKey() != null ? "Connected Stripe" : "Disconnected Stripe");
            }
            if (dirty.contains("websiteEnabled")) {
                parts.add(s.isWebsiteEnabled() ? "Set up Pages (turned the website on)" : "Turned the website off");
            } else if (dirty.stream().anyMatch(d -> d.startsWith("website"))) {
                parts.add("Changed the website");
            }
            if (dirty.stream().anyMatch(d -> d.startsWith("tv") || d.startsWith("emergency"))) {
                parts.add("Changed the Screens settings");
            }
            if (dirty.contains("appStatus") || dirty.stream().anyMatch(d -> d.startsWith("app"))) {
                parts.add("Changed the Application");
            }
            if (dirty.stream().anyMatch(d -> d.startsWith("donations") || d.equals("payment"))) {
                parts.add("Changed the donation settings");
            }
            if (dirty.stream().anyMatch(d -> Set.of("name", "organisation", "about", "charityNumber", "logoUrl", "logoKey",
                    "address", "contact", "location", "capacity", "services", "facilities").contains(d))) {
                parts.add("Updated the masjid details");
            }
            if (parts.isEmpty()) return null;
            return new Entry(s.getMasjidId(), "MasjidSettings", s.getId(), String.join(" · ", parts));
        }
        return null;
    }

    private void insert(AdminUser admin, Entry entry, String action) {
        insertRow(UUID.randomUUID(), admin, entry, action);
    }

    private void insertRow(UUID id, AdminUser admin, Entry entry, String action) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("type", TYPE);
        values.put("summary", entry.summary());
        jdbc.update("""
                INSERT INTO audit_logs (id, masjid_id, user_id, action, entity_type, entity_id, new_values, created_at)
                VALUES (?, ?, ?, ?, ?, ?, CAST(? AS jsonb), ?)
                """, id, entry.masjidId(), admin.getId(), action, entry.entityType(), entry.entityId(),
                json(values), LocalDateTime.now(ZoneOffset.UTC));
    }

    /** One line per request and action for prayer times: "Added prayer times for 30 days (1 Dec 2026 – 30 Dec 2026)". */
    private void prayer(AdminUser admin, Entry entry, PrayerTime p, String action) {
        String verb = switch (action) {
            case "CREATE" -> "Added";
            case "DELETE" -> "Removed";
            default -> "Edited";
        };
        @SuppressWarnings("unchecked")
        Map<String, PrayerBatch> batches = batchStore();
        String key = entry.masjidId() + ":" + action;
        PrayerBatch batch = batches == null ? null : batches.get(key);
        if (batch == null) {
            batch = new PrayerBatch(UUID.randomUUID(), new ArrayList<>());
            batch.days().add(p.getDate());
            if (batches != null) batches.put(key, batch);
            insertRow(batch.id(), admin, new Entry(entry.masjidId(), "PrayerTime", p.getId(),
                    verb + " prayer times for " + DAY.format(p.getDate())), action);
            return;
        }
        batch.days().add(p.getDate());
        LocalDate first = batch.days().stream().min(LocalDate::compareTo).orElseThrow();
        LocalDate last = batch.days().stream().max(LocalDate::compareTo).orElseThrow();
        String summary = verb + " prayer times for " + batch.days().size() + " days ("
                + DAY.format(first) + " – " + DAY.format(last) + ")";
        jdbc.update("UPDATE audit_logs SET new_values = jsonb_set(new_values, '{summary}', to_jsonb(CAST(? AS text))) WHERE id = ?",
                summary, batch.id());
    }

    record PrayerBatch(UUID id, List<LocalDate> days) {
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private Map<String, PrayerBatch> batchStore() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return null;
        Object existing = TransactionSynchronizationManager.getResource(PRAYER_KEY);
        if (existing instanceof Map map) return map;
        Map<String, PrayerBatch> map = new HashMap<>();
        TransactionSynchronizationManager.bindResource(PRAYER_KEY, map);
        TransactionSynchronizationManager.registerSynchronization(new org.springframework.transaction.support.TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                TransactionSynchronizationManager.unbindResourceIfPossible(PRAYER_KEY);
            }
        });
        return map;
    }

    private AdminUser signedInAdmin() {
        if (RequestContextHolder.getRequestAttributes() == null) return null;
        try {
            AuthRequestContainer container = authRequestContainer.getIfAvailable();
            return container == null ? null : container.getAdminUser();
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private String json(Map<String, Object> values) {
        try {
            return objectMapper.writeValueAsString(values);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }
}

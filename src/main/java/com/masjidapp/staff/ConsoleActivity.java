package com.masjidapp.staff;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.AuditLog;
import com.masjidapp.repository.AuditLogRepository;
import com.masjidapp.staff.ConsoleViews.ActivityEntry;
import com.masjidapp.staff.ConsoleViews.MasjidRef;
import com.masjidapp.staff.ConsoleViews.Who;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * The MG Console activity log: our team's actions on masjids (audit_logs, entity
 * type "Masjid"), plus key masjid events read from where they already live:
 * call bookings (demo_bookings) and admins' first sign-in and own password.
 */
@Component
@RequiredArgsConstructor
public class ConsoleActivity {

    public static final String ONBOARDING = "onboarding";
    public static final String LOGIN = "login";
    public static final String PAUSE_REMOVE = "pause_remove";
    public static final String EDIT = "edit";
    /** A masjid moved to another plan, or a plan's features changed. */
    public static final String PLAN = "plan";
    public static final String CALL_REQUEST = "call_request";
    /** A masjid admin's own create, edit or delete (see AdminActivityListener). */
    public static final String ADMIN_CHANGE = com.masjidapp.activity.AdminActivityListener.TYPE;

    static final String ENTITY_TYPE = "Masjid";
    private static final int MAX_ENTRIES = 5000;
    private static final ZoneId UK = ZoneId.of("Europe/London");
    private static final DateTimeFormatter CALL_TIME = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.UK);

    private final AuditLogRepository auditLogRepository;
    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    /** Records one of our team's actions on a masjid. Call inside a root transaction. */
    public void record(UUID masjidId, AdminUser staff, String action, String type, String summary,
                       Map<String, Object> oldValues, Map<String, Object> newValues, String ip, String userAgent) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("type", type);
        values.put("summary", summary);
        if (newValues != null) {
            values.putAll(newValues);
        }
        auditLogRepository.save(AuditLog.builder()
                .masjidId(masjidId)
                .user(staff)
                .action(action)
                .entityType(ENTITY_TYPE)
                .entityId(masjidId)
                .oldValues(oldValues)
                .newValues(values)
                .ipAddress(ip)
                .userAgent(userAgent)
                .build());
    }

    /** Everything, newest first; only one masjid's when {@code masjidId} is given. */
    public List<ActivityEntry> entries(UUID masjidId) {
        return TenantContext.runAsRoot(() -> {
            MapSqlParameterSource params = new MapSqlParameterSource("m", masjidId).addValue("max", MAX_ENTRIES);
            Map<UUID, String> names = new HashMap<>();
            jdbc.query("SELECT id, name FROM masjids", rs -> {
                names.put(rs.getObject("id", UUID.class), rs.getString("name"));
            });
            List<ActivityEntry> entries = new ArrayList<>();

            jdbc.query("""
                    SELECT l.id, l.created_at, l.masjid_id, l.action, l.new_values::text AS new_v,
                           u.full_name, u.is_platform_staff, u.staff_team
                    FROM audit_logs l LEFT JOIN admin_users u ON u.id = l.user_id
                    WHERE (l.entity_type = 'Masjid' OR l.new_values ->> 'type' = 'admin_change')
                      AND (CAST(:m AS uuid) IS NULL OR l.masjid_id = :m)
                    ORDER BY l.created_at DESC LIMIT :max
                    """, params, rs -> {
                entries.add(fromAudit(rs, names));
            });

            jdbc.query("""
                    SELECT id, starts_at, created_at, name, masjid_name, status, handled_by, handled_at, reason, masjid_id
                    FROM demo_bookings WHERE CAST(:m AS uuid) IS NULL OR masjid_id = :m
                    """, params, rs -> {
                UUID id = rs.getObject("id", UUID.class);
                UUID linked = rs.getObject("masjid_id", UUID.class);
                MasjidRef ref = linked == null ? null : new MasjidRef(linked, names.get(linked));
                entries.add(new ActivityEntry("call-" + id, instant(rs, "created_at"),
                        new Who(rs.getString("name"), "website", "Website"),
                        "Booked a call for " + CALL_TIME.format(instant(rs, "starts_at").atZone(UK)) + " UK time"
                                + (ref == null ? " · " + rs.getString("masjid_name") : ""),
                        ref, CALL_REQUEST, null));
                Instant handledAt = instant(rs, "handled_at");
                if (handledAt == null) {
                    return;
                }
                Who by = new Who(rs.getString("handled_by"), "staff", null);
                if ("not_a_fit".equals(rs.getString("status"))) {
                    String reason = rs.getString("reason");
                    entries.add(new ActivityEntry("call-" + id + "-nf", handledAt, by,
                            "Marked " + rs.getString("masjid_name") + " as not a fit"
                                    + (reason == null || reason.isBlank() ? "" : " · Reason: " + reason),
                            ref, CALL_REQUEST, null));
                } else if ("onboarded".equals(rs.getString("status"))) {
                    entries.add(new ActivityEntry("call-" + id + "-ob", handledAt, by,
                            "Started onboarding from the call request", ref, CALL_REQUEST, null));
                }
            });

            jdbc.query("""
                    SELECT u.id, u.full_name, u.first_login_at, u.password_set_at, am.masjid_id
                    FROM admin_masjid_memberships am JOIN admin_users u ON u.id = am.admin_user_id
                    WHERE NOT u.is_platform_staff
                      AND (u.first_login_at IS NOT NULL OR u.password_set_at IS NOT NULL)
                      AND (CAST(:m AS uuid) IS NULL OR am.masjid_id = :m)
                    """, params, rs -> {
                UUID masjid = rs.getObject("masjid_id", UUID.class);
                MasjidRef ref = new MasjidRef(masjid, names.get(masjid));
                Who who = new Who(rs.getString("full_name"), "admin", "Masjid admin");
                String key = "admin-" + rs.getObject("id", UUID.class) + "-" + masjid;
                Instant first = instant(rs, "first_login_at");
                Instant password = instant(rs, "password_set_at");
                // Choosing a password within minutes of the first sign-in is one event.
                boolean together = first != null && password != null
                        && Duration.between(first, password).abs().compareTo(Duration.ofMinutes(15)) <= 0;
                if (first != null) {
                    entries.add(new ActivityEntry(key + "-first", first, who,
                            together ? "Signed in for the first time and set their own password"
                                    : "Signed in for the first time", ref, LOGIN, null));
                }
                if (password != null && !together) {
                    entries.add(new ActivityEntry(key + "-password", password, who, "Set their own password",
                            ref, LOGIN, null));
                }
            });

            if (masjidId == null) {
                // Plan settings apply to every masjid on the plan, so they show only in the full log.
                jdbc.query("""
                        SELECT c.id, c.created_at, c.summary, u.full_name, u.staff_team
                        FROM plan_changes c LEFT JOIN admin_users u ON u.id = c.user_id
                        ORDER BY c.created_at DESC LIMIT :max
                        """, params, rs -> {
                    String name = rs.getString("full_name");
                    Who who = new Who(name != null ? name : "Masjid Guide", "staff",
                            rs.getString("staff_team") != null ? rs.getString("staff_team") : "Our team");
                    entries.add(new ActivityEntry("plan-" + rs.getObject("id", UUID.class), instant(rs, "created_at"),
                            who, rs.getString("summary"), null, PLAN, null));
                });
            }

            entries.sort(Comparator.comparing(ActivityEntry::at, Comparator.nullsLast(Comparator.reverseOrder())));
            return entries.size() > MAX_ENTRIES ? List.copyOf(entries.subList(0, MAX_ENTRIES)) : entries;
        });
    }

    /** The log as CSV, filtered like the console's table. */
    public String csv(UUID masjidId, String type, Integer days) {
        Instant since = days == null ? null : Instant.now().minus(Duration.ofDays(days));
        StringBuilder out = new StringBuilder("When,Who,Team,What,Masjid,Type\n");
        DateTimeFormatter when = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(UK);
        for (ActivityEntry e : entries(masjidId)) {
            if ((type != null && !type.isBlank() && !type.equals(e.type()))
                    || (since != null && e.at() != null && e.at().isBefore(since))) {
                continue;
            }
            out.append(String.join(",", cell(e.at() == null ? "" : when.format(e.at())), cell(e.who().name()),
                    cell(e.who().team()), cell(e.what()), cell(e.masjid() == null ? "" : e.masjid().name()),
                    cell(e.type()))).append('\n');
        }
        return out.toString();
    }

    private ActivityEntry fromAudit(ResultSet rs, Map<UUID, String> names) throws SQLException {
        UUID masjid = rs.getObject("masjid_id", UUID.class);
        Map<String, Object> values = json(rs.getString("new_v"));
        String action = rs.getString("action");
        String type = values.get("type") instanceof String t ? t : legacyType(action, values);
        String what = values.get("summary") instanceof String s ? s : legacySummary(action, values);
        String name = rs.getString("full_name");
        boolean staff = rs.getBoolean("is_platform_staff");
        Who who = name == null ? new Who("Masjid Guide", "staff", null)
                : new Who(name, staff ? "staff" : "admin",
                staff ? (rs.getString("staff_team") != null ? rs.getString("staff_team") : "Our team") : "Masjid admin");
        return new ActivityEntry(rs.getObject("id", UUID.class).toString(), instant(rs, "created_at"), who, what,
                new MasjidRef(masjid, names.get(masjid)), type, null);
    }

    /** Entries written before MG-215 by the first staff API. */
    private static String legacyType(String action, Map<String, Object> values) {
        if ("CREATE".equals(action)) return ONBOARDING;
        return values.containsKey("status") ? PAUSE_REMOVE : EDIT;
    }

    private static String legacySummary(String action, Map<String, Object> values) {
        if ("CREATE".equals(action)) return "Created the masjid";
        Object status = values.get("status");
        if ("suspended".equals(status)) return "Paused the masjid";
        if ("active".equals(status)) return "Turned the masjid back on";
        return "Edited the masjid";
    }

    private Map<String, Object> json(String text) {
        if (text == null || text.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(text, new TypeReference<>() {
            });
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        Timestamp t = rs.getTimestamp(column);
        return t == null ? null : t.toInstant();
    }

    private static String cell(String value) {
        if (value == null) return "";
        // Spreadsheets run cells that start with these as formulas.
        String safe = value.matches("^[=+\\-@\\t\\r].*") ? "'" + value : value;
        return "\"" + safe.replace("\"", "\"\"") + "\"";
    }
}

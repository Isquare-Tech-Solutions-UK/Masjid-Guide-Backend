package com.masjidapp.plans;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The three plans and what each includes. Our team sets a masjid's plan
 * (masjids.plan) and configures the plans from the MG Console; every product
 * reads a masjid's features from here.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PlanService {

    public static final String FREE = "free";
    public static final Set<String> KEYS = Set.of("free", "starter", "pro");
    /** Other server instances pick up a saved plan within this time. */
    private static final Duration CACHE_FOR = Duration.ofSeconds(30);
    private static final TypeReference<LinkedHashMap<String, Object>> MAP = new TypeReference<>() {
    };

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    private volatile Map<String, Plan> cache;
    private volatile Instant cachedAt = Instant.EPOCH;

    /** A feature as the Console and Admin show it. */
    public record FeatureInfo(String key, String group, String label, String kind) {
        static FeatureInfo of(PlanFeature f) {
            return new FeatureInfo(f.key(), f.group(), f.label(), f.kind().name().toLowerCase(Locale.ROOT));
        }
    }

    /** One plan: its features in {@link PlanFeature} order. */
    public record Plan(String key, String name, int order, Map<String, Object> features, Instant updatedAt,
                       String updatedBy) {
        public boolean has(PlanFeature feature) {
            return Boolean.TRUE.equals(features.get(feature.key()));
        }

        /** The limit, or null for unlimited. */
        public Integer limit(PlanFeature feature) {
            Object value = features.get(feature.key());
            return value instanceof Number n ? n.intValue() : null;
        }
    }

    /** A plan in the Console, with how many masjids are on it. */
    public record PlanWithCount(String key, String name, Map<String, Object> features, Instant updatedAt,
                                String updatedBy, long masjids) {
    }

    public record Catalogue(List<FeatureInfo> features, List<Plan> plans) {
    }

    /** The plan key, lower case; anything unknown counts as Free. */
    public static String keyOf(String raw) {
        String plan = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return KEYS.contains(plan) ? plan : FREE;
    }

    public static List<FeatureInfo> featureInfo() {
        return Arrays.stream(PlanFeature.values()).map(FeatureInfo::of).toList();
    }

    /** Every plan, Free first. */
    public List<Plan> all() {
        return load().values().stream().sorted((a, b) -> Integer.compare(a.order(), b.order())).toList();
    }

    public Catalogue catalogue() {
        return new Catalogue(featureInfo(), all());
    }

    /** The plan a masjid is on (unknown counts as Free). */
    public Plan plan(String rawKey) {
        Plan plan = load().get(keyOf(rawKey));
        if (plan == null) {
            throw new IllegalStateException("Plan missing from the plans table: " + keyOf(rawKey));
        }
        return plan;
    }

    public List<PlanWithCount> withCounts() {
        Map<String, Long> counts = new HashMap<>();
        TenantContext.runAsRoot(() -> jdbc.query(
                "SELECT plan, count(*) AS n FROM masjids WHERE status <> 'removed' GROUP BY plan",
                new MapSqlParameterSource(),
                rs -> {
                    counts.merge(keyOf(rs.getString("plan")), rs.getLong("n"), Long::sum);
                }));
        return all().stream().map(p -> new PlanWithCount(p.key(), p.name(), p.features(), p.updatedAt(),
                p.updatedBy(), counts.getOrDefault(p.key(), 0L))).toList();
    }

    /**
     * Saves the features sent for a plan (keys left out keep their value) and
     * records what changed. Applies at once to every masjid on the plan.
     */
    public PlanWithCount update(String key, Map<String, Object> changes, AdminUser staff, String ip,
                                String userAgent) {
        if (!KEYS.contains(key)) {
            throw new ResourceNotFoundException("Plan not found: " + key);
        }
        TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(tx -> save(key, changes, staff, ip,
                userAgent)));
        return withCounts().stream().filter(p -> p.key().equals(key)).findFirst().orElseThrow();
    }

    private void save(String key, Map<String, Object> changes, AdminUser staff, String ip, String userAgent) {
        Plan current = fresh().get(key);
        Map<String, Object> merged = merge(current.features(), changes);
        String summary = summary(current.name(), current.features(), merged);
        if (summary != null) {
            String by = staff == null ? null : staff.getFullName();
            jdbc.update("""
                    UPDATE plans SET features = CAST(:f AS jsonb), updated_at = now(), updated_by = :by
                    WHERE key = :k
                    """, new MapSqlParameterSource("f", json(merged)).addValue("by", by).addValue("k", key));
            Map<String, Object> oldValues = new LinkedHashMap<>();
            Map<String, Object> newValues = new LinkedHashMap<>();
            merged.forEach((k, v) -> {
                if (!Objects.equals(current.features().get(k), v)) {
                    oldValues.put(k, current.features().get(k));
                    newValues.put(k, v);
                }
            });
            jdbc.update("""
                    INSERT INTO plan_changes (plan_key, user_id, summary, old_values, new_values, ip_address, user_agent)
                    VALUES (:k, :u, :s, CAST(:o AS jsonb), CAST(:n AS jsonb), :ip, :ua)
                    """, new MapSqlParameterSource("k", key)
                    .addValue("u", staff == null ? null : staff.getId())
                    .addValue("s", summary.length() > 1000 ? summary.substring(0, 997) + "…" : summary)
                    .addValue("o", json(oldValues)).addValue("n", json(newValues))
                    .addValue("ip", ip).addValue("ua", userAgent));
            // masjids.product_* are each masjid's record of its products: they follow the plan.
            for (PlanFeature product : List.of(PlanFeature.PRODUCT_APP, PlanFeature.PRODUCT_PAGES,
                    PlanFeature.PRODUCT_SCREENS)) {
                if (newValues.containsKey(product.key())) {
                    String column = "product_" + product.key().substring("product.".length());
                    jdbc.update("UPDATE masjids SET " + column + " = :on WHERE lower(trim(plan)) = :k"
                                    + (FREE.equals(key) ? " OR plan IS NULL OR lower(trim(plan)) NOT IN ('free', 'starter', 'pro')" : ""),
                            new MapSqlParameterSource("on", newValues.get(product.key())).addValue("k", key));
                }
            }
            log.info("Plan {} changed by {}: {}", key, by, summary);
            cache = null;
        }
    }

    /**
     * The plan's features with {@code changes} applied, checked against
     * {@link PlanFeature}: on/off takes true or false, a limit a whole number
     * from 0 or null (unlimited).
     */
    static Map<String, Object> merge(Map<String, Object> current, Map<String, Object> changes) {
        Map<String, Object> merged = new LinkedHashMap<>(current);
        if (changes != null) {
            changes.forEach((key, value) -> {
                PlanFeature feature = PlanFeature.of(key).orElseThrow(() ->
                        MARequestException.forField("features." + key, "Unknown feature"));
                merged.put(key, checked(feature, value));
            });
        }
        return normalised(merged);
    }

    private static Object checked(PlanFeature feature, Object value) {
        String field = "features." + feature.key();
        if (feature.kind() == PlanFeature.Kind.ON_OFF) {
            if (value instanceof Boolean) {
                return value;
            }
            throw MARequestException.forField(field, "Turn it on or off");
        }
        if (value == null) {
            return null;
        }
        if (value instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())
                && n.longValue() >= 0 && n.longValue() <= 1_000_000) {
            return n.intValue();
        }
        throw MARequestException.forField(field, "Use a whole number from 0, or leave it blank for unlimited");
    }

    /** Every feature in {@link PlanFeature} order; a missing one is off (or a limit of 0). */
    static Map<String, Object> normalised(Map<String, Object> stored) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (PlanFeature f : PlanFeature.values()) {
            Object value = stored.get(f.key());
            if (f.kind() == PlanFeature.Kind.ON_OFF) {
                out.put(f.key(), Boolean.TRUE.equals(value));
            } else if (stored.containsKey(f.key())) {
                out.put(f.key(), value instanceof Number n ? n.intValue() : null);
            } else {
                out.put(f.key(), 0);
            }
        }
        return out;
    }

    /** "Turned on Giving in the app · Set TV screens to 3 on Free", or null when nothing changed. */
    static String summary(String planName, Map<String, Object> before, Map<String, Object> after) {
        List<String> parts = new ArrayList<>();
        for (PlanFeature f : PlanFeature.values()) {
            Object was = before.get(f.key());
            Object now = after.get(f.key());
            if (Objects.equals(was, now)) {
                continue;
            }
            if (f.kind() == PlanFeature.Kind.ON_OFF) {
                parts.add((Boolean.TRUE.equals(now) ? "Turned on " : "Turned off ") + f.label());
            } else {
                parts.add("Set " + f.label() + " to " + (now == null ? "unlimited" : now));
            }
        }
        return parts.isEmpty() ? null : String.join(" · ", parts) + " on the " + planName + " plan";
    }

    private Map<String, Plan> load() {
        Map<String, Plan> plans = cache;
        if (plans == null || Instant.now().isAfter(cachedAt.plus(CACHE_FOR))) {
            plans = fresh();
            cache = plans;
            cachedAt = Instant.now();
        }
        return plans;
    }

    private Map<String, Plan> fresh() {
        Map<String, Plan> plans = new LinkedHashMap<>();
        jdbc.query("SELECT key, name, sort_order, features::text AS f, updated_at, updated_by FROM plans",
                new MapSqlParameterSource(), rs -> {
                    String key = rs.getString("key");
                    plans.put(key, new Plan(key, rs.getString("name"), rs.getInt("sort_order"),
                            normalised(parse(rs.getString("f"))),
                            rs.getTimestamp("updated_at") == null ? null : rs.getTimestamp("updated_at").toInstant(),
                            rs.getString("updated_by")));
                });
        return plans;
    }

    private Map<String, Object> parse(String json) {
        try {
            return json == null ? Map.of() : objectMapper.readValue(json, MAP);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Unreadable plan features", e);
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

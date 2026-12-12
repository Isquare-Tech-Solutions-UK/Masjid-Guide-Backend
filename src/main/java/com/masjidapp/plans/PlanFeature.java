package com.masjidapp.plans;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Everything a plan can include. Each plan stores a value per key (plans.features):
 * {@link Kind#ON_OFF} is true or false; {@link Kind#LIMIT} is a whole number, or
 * null for unlimited. Add a key here and to every plan in a migration.
 */
public enum PlanFeature {

    PRODUCT_APP("product.app", "Products", "MG App — the masjid’s own app", Kind.ON_OFF),
    PRODUCT_PAGES("product.pages", "Products", "MG Pages — the website", Kind.ON_OFF),
    PRODUCT_SCREENS("product.screens", "Products", "MG Screens — prayer times on TVs", Kind.ON_OFF),

    ANNOUNCEMENTS_PER_MONTH("announcements.per_month", "Announcements & events", "Announcements a month", Kind.LIMIT),
    EVENTS_PER_MONTH("events.per_month", "Announcements & events", "Events a month", Kind.LIMIT),
    PUSH_NOTIFICATIONS("push.notifications", "Announcements & events", "Push notifications to phones", Kind.ON_OFF),
    POSTS_SCHEDULING("posts.scheduling", "Announcements & events", "Scheduled and repeating posts", Kind.ON_OFF),

    DONATIONS_ONLINE("donations.online", "Donations & campaigns", "Campaigns and online giving", Kind.ON_OFF),
    DONATIONS_IN_APP("donations.in_app", "Donations & campaigns", "Giving in the app", Kind.ON_OFF),
    DONATIONS_CAMPAIGN_TOOLS("donations.campaign_tools", "Donations & campaigns", "Campaign tools", Kind.ON_OFF),

    APP_ANY_COLOUR("app.any_colour", "MG App", "Any brand colour (otherwise 5 colours)", Kind.ON_OFF),

    WEBSITE_THEMES("website.themes", "MG Pages", "Website themes", Kind.LIMIT),
    WEBSITE_CUSTOM_DOMAIN("website.custom_domain", "MG Pages", "Own domain", Kind.ON_OFF),

    TV_SCREENS("tv.screens", "MG Screens", "TV screens", Kind.LIMIT),
    TV_COLOUR_SETS("tv.colour_sets", "MG Screens", "Screen colour sets", Kind.LIMIT),
    TV_CUSTOM_SLIDES("tv.custom_slides", "MG Screens", "Custom slides and per-screen content", Kind.ON_OFF),

    RAMADAN_WEB_TV("ramadan.web_tv", "Ramadan Mode", "Ramadan on the website and TVs", Kind.ON_OFF),
    RAMADAN_APP("ramadan.app", "Ramadan Mode", "Ramadan in the app and sponsor an iftar", Kind.ON_OFF),
    RAMADAN_GIVING_REPORTS("ramadan.giving_reports", "Ramadan Mode", "Nightly giving and Ramadan report", Kind.ON_OFF),

    STORAGE_GB("storage.gb", "Storage & support", "Storage for images (GB)", Kind.LIMIT),
    SUPPORT_PRIORITY("support.priority", "Storage & support", "Priority phone help", Kind.ON_OFF),
    INSIGHTS_REPORTS("insights.reports", "Storage & support", "Insights and reports", Kind.ON_OFF);

    public enum Kind {
        /** true or false */
        ON_OFF,
        /** a whole number, or null for unlimited */
        LIMIT
    }

    private static final Map<String, PlanFeature> BY_KEY = Arrays.stream(values())
            .collect(Collectors.toUnmodifiableMap(PlanFeature::key, Function.identity()));

    private final String key;
    private final String group;
    private final String label;
    private final Kind kind;

    PlanFeature(String key, String group, String label, Kind kind) {
        this.key = key;
        this.group = group;
        this.label = label;
        this.kind = kind;
    }

    public String key() {
        return key;
    }

    public String group() {
        return group;
    }

    public String label() {
        return label;
    }

    public Kind kind() {
        return kind;
    }

    public static Optional<PlanFeature> of(String key) {
        return Optional.ofNullable(key == null ? null : BY_KEY.get(key));
    }
}

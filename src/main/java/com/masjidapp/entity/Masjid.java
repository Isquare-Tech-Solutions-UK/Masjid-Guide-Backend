package com.masjidapp.entity;

import com.masjidapp.contentchange.MasjidContent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * A tenant. Every masjid-owned row points at one of these through its
 * {@code masjid_id}. This table itself is global: it is read to resolve the
 * tenant from a subdomain or header before any tenant is known.
 */
@Entity
@Table(name = "masjids")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Masjid implements MasjidContent {

    public static final String STATUS_ACTIVE = "active";
    public static final String STATUS_SUSPENDED = "suspended";
    /** Removed by our team in the MG Console; kept for 30 days, then deleted. */
    public static final String STATUS_REMOVED = "removed";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Subdomain label: {@code alnoor} serves {@code alnoor.masjidguide.com}. */
    @Column(nullable = false, unique = true, length = 63)
    private String slug;

    @Column(nullable = false)
    private String name;

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String status = STATUS_ACTIVE;

    /** IANA zone used for scheduled announcements and prayer-day boundaries. */
    @Column(nullable = false, length = 64)
    @Builder.Default
    private String timezone = "Europe/London";

    @Column(nullable = false, length = 20)
    @Builder.Default
    private String plan = "free";

    /** Standing Jumu'ah times, for Fridays whose timetable row has none. */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "jumuah_times", columnDefinition = "jsonb")
    private com.fasterxml.jackson.databind.JsonNode jumuahTimes;

    /** The masjid's event types, e.g. ["Talk","Class"]; null means the default list. */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "event_types", columnDefinition = "jsonb")
    private com.fasterxml.jackson.databind.JsonNode eventTypes;


    /** Event types switched off in Quick settings: kept on old events, not offered. */
    @org.hibernate.annotations.JdbcTypeCode(org.hibernate.type.SqlTypes.JSON)
    @Column(name = "hidden_event_types", columnDefinition = "jsonb")
    private com.fasterxml.jackson.databind.JsonNode hiddenEventTypes;

    /** Products on the plan (MG Console): Application, Pages (website) and Screens (TV). */
    @Column(name = "product_app", nullable = false)
    @Builder.Default
    private boolean productApp = false;

    @Column(name = "product_pages", nullable = false)
    @Builder.Default
    private boolean productPages = true;

    @Column(name = "product_screens", nullable = false)
    @Builder.Default
    private boolean productScreens = false;

    @Column(name = "plan_since")
    private LocalDateTime planSince;

    @Column(name = "plan_set_by", length = 100)
    private String planSetBy;

    @Column(name = "onboarded_by", length = 100)
    private String onboardedBy;

    @Column(name = "paused_at")
    private LocalDateTime pausedAt;

    @Column(name = "paused_by", length = 100)
    private String pausedBy;

    @Column(name = "paused_reason", length = 200)
    private String pausedReason;

    @Column(name = "removed_at")
    private LocalDateTime removedAt;

    @Column(name = "removed_by", length = 100)
    private String removedBy;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    /** A masjid is its own tenant: saving it changes what every product shows. */
    @Override
    public UUID getMasjidId() {
        return id;
    }

    public boolean isActive() {
        return STATUS_ACTIVE.equals(status);
    }

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = createdAt;
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }
}

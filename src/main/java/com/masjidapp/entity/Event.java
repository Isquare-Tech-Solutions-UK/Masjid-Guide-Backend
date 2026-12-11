package com.masjidapp.entity;

import com.masjidapp.contentchange.MasjidContent;
import org.hibernate.annotations.TenantId;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcType;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.dialect.PostgreSQLEnumJdbcType;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.hibernate.annotations.SQLRestriction;

@Entity
@Table(name = "events")
@SQLRestriction("is_deleted = false")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Event implements MasjidContent {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    /** Owning masjid. Set by Hibernate from the current tenant on insert and
     *  added to every query, so one masjid never sees another's rows. */
    @TenantId
    @Column(name = "masjid_id", nullable = false, updatable = false)
    private UUID masjidId;

    @Column(nullable = false, length = 255)
    private String title;

    @Column(nullable = false, length = 255)
    private String speaker;

    @Column(name = "date", nullable = false)
    private LocalDateTime date;

    @Column(name = "end_date")
    private LocalDateTime endDate;

    @Column(length = 500)
    private String link;

    /**
     * JSONB column storing list of image URLs.
     * Example:
     * ["https://.../event-1.jpg", "https://.../event-2.png"]
     */
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    @Builder.Default
    private List<String> images = new ArrayList<>();

    @Column(nullable = false, columnDefinition = "text")
    private String description;

    @Column(nullable = false, length = 255)
    private String venue;

    @Enumerated(EnumType.STRING)
    @JdbcType(PostgreSQLEnumJdbcType.class)
    @Column(columnDefinition = "event_status")
    @Builder.Default
    private EventStatus status = EventStatus.draft;

    @Column(name = "notification_sent")
    @Builder.Default
    private boolean notificationSent = false;

    @Column(name = "notification_sent_at")
    private LocalDateTime notificationSentAt;

    @ManyToOne
    @JoinColumn(name = "created_by")
    private AdminUser createdBy;

    @Column(name = "published_at")
    private LocalDateTime publishedAt;

    /** When the 12-hour reminder went out; cleared when the event moves. */
    @Column(name = "reminder_sent_at")
    private LocalDateTime reminderSentAt;

    @Column(name = "cancelled_at")
    private LocalDateTime cancelledAt;

    /** One of the masjid's event types, e.g. "Talk"; null when none was picked. */
    @Column(name = "event_type", length = 20)
    private String eventType;

    /** Full name of the admin who cancelled it, as it was then. */
    @Column(name = "cancelled_by_name", length = 100)
    private String cancelledByName;

    /** Shown to members with a cancelled event. */
    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;

    /** The repeat rule this event is an occurrence of; null for a one-off event. */
    @ManyToOne
    @JoinColumn(name = "series_id")
    private com.masjidapp.events.EventSeries series;

    /** Where it shows: the app, the masjid website, the TV. */
    @jakarta.persistence.Embedded
    @Builder.Default
    private ChannelFlags channels = ChannelFlags.everywhere();

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @Column(name = "is_deleted", nullable = false)
    @Builder.Default
    private boolean isDeleted = false;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    @ManyToOne
    @JoinColumn(name = "deleted_by")
    private AdminUser deletedBy;

    @PrePersist
    protected void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}



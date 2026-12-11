package com.masjidapp.events;

import com.masjidapp.contentchange.MasjidContent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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
import org.hibernate.annotations.TenantId;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/** The repeat rule of a repeating event. Its occurrences are events rows with this series_id. */
@Entity
@Table(name = "event_series")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EventSeries implements MasjidContent {

    public enum Frequency { DAILY, WEEKLY, MONTHLY }

    /** Monthly on the same date (the 15th) or the same weekday (the first Friday; 5th means last). */
    public enum MonthlyBy { DAY_OF_MONTH, WEEKDAY }

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @TenantId
    @Column(name = "masjid_id", nullable = false, updatable = false)
    private UUID masjidId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private Frequency frequency;

    /** Every N days, weeks or months. */
    @Column(name = "interval_count", nullable = false)
    @Builder.Default
    private int intervalCount = 1;

    /** Weekly only: MON,FRI. Empty means the weekday of starts_on. */
    @Column(name = "days_of_week", length = 30)
    private String daysOfWeek;

    @Enumerated(EnumType.STRING)
    @Column(name = "monthly_by", length = 15)
    private MonthlyBy monthlyBy;

    @Column(name = "starts_on", nullable = false)
    private LocalDate startsOn;

    /** Last day an occurrence may fall on; null with maxCount null means no end. */
    @Column(name = "until_date")
    private LocalDate untilDate;

    /** Number of occurrences counted from starts_on. */
    @Column(name = "max_count")
    private Integer maxCount;

    /** Occurrences exist up to this day. */
    @Column(name = "generated_until", nullable = false)
    private LocalDate generatedUntil;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    public Set<DayOfWeek> days() {
        if (daysOfWeek == null || daysOfWeek.isBlank()) {
            return EnumSet.of(startsOn.getDayOfWeek());
        }
        return Arrays.stream(daysOfWeek.split(","))
                .map(String::trim)
                .map(EventSeries::parseDay)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
    }

    static DayOfWeek parseDay(String raw) {
        String key = raw.trim().toUpperCase();
        for (DayOfWeek day : DayOfWeek.values()) {
            if (key.length() >= 3 && day.name().startsWith(key)) {
                return day;
            }
        }
        throw new IllegalArgumentException("Unknown day \"" + raw + "\". Use MON, TUE, WED, THU, FRI, SAT or SUN");
    }

    public boolean hasEnd() {
        return untilDate != null || maxCount != null;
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

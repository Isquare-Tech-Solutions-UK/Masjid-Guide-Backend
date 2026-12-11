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
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcType;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.dialect.PostgreSQLEnumJdbcType;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "campaigns")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Campaign implements MasjidContent {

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

    @Column(nullable = false)
    private String description;

    @Column(nullable = false, length = 50)
    private String category;

    @Enumerated(EnumType.STRING)
    @JdbcType(PostgreSQLEnumJdbcType.class)
    @Column(columnDefinition = "campaign_status")
    @Builder.Default
    private CampaignStatus status = CampaignStatus.draft;

    @Column(name = "goal_amount")
    private BigDecimal goalAmount;

    @Column(name = "raised_amount")
    private BigDecimal raisedAmount;

    @Column(name = "donor_count")
    private Integer donorCount;

    @Column(name = "start_date")
    private LocalDate startDate;

    @Column(name = "end_date")
    private LocalDate endDate;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    private String media;

    @ManyToOne
    @JoinColumn(name = "created_by")
    private AdminUser createdBy;

    @Column(name = "published_at")
    private Instant publishedAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @Column(name = "created_at")
    private Instant createdAt;

    @Column(name = "updated_at")
    private Instant updatedAt;

    @Column(name = "show_on_app", nullable = false)
    @Builder.Default
    private boolean showOnApp = true;

    @Column(name = "show_on_website", nullable = false)
    @Builder.Default
    private boolean showOnWebsite = true;

    @Column(name = "show_on_tv", nullable = false)
    @Builder.Default
    private boolean showOnTv = false;

    /** Stop taking gifts and mark the campaign completed once the goal is reached. */
    @Column(name = "close_on_goal", nullable = false)
    @Builder.Default
    private boolean closeOnGoal = true;

    /** Amount buttons in the app, comma separated whole pounds, e.g. "25,50,100". */
    @Column(name = "suggested_amounts", nullable = false, length = 100)
    @Builder.Default
    private String suggestedAmounts = "25,50,100";

    @Column(name = "show_recent_donors", nullable = false)
    @Builder.Default
    private boolean showRecentDonors = true;

    /** Shown on the campaign in the app after it ends. */
    @Column(name = "thank_you_message", length = 500)
    private String thankYouMessage;

}

package com.masjidapp.dto.campaign;

import java.util.List;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.masjidapp.dto.response.AdminUserResponse;
import com.masjidapp.entity.Campaign;
import com.masjidapp.entity.CampaignStatus;
import lombok.Builder;
import lombok.Data;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Data
@Builder
public class CampaignDto {
    private UUID id;
    private String title;
    private String description;
    private String category;
    private CampaignStatus status;
    private BigDecimal goalAmount;
    private BigDecimal raisedAmount;
    /**
     * Raised as a whole percentage of the goal, rounded down (so 100 only once the goal is met)
     * and capped at 100. The one figure every screen shows (MG-218, B8); null without a goal.
     */
    private Integer percentRaised;
    private Integer donorCount;
    private LocalDate startDate;
    private LocalDate endDate;
    private AdminUserResponse createdBy;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant endedAt;
    private Instant publishedAt;
    private boolean showOnApp;
    private boolean showOnWebsite;
    private boolean showOnTv;
    private boolean closeOnGoal;
    private List<Integer> suggestedAmounts;
    private boolean showRecentDonors;
    private String thankYouMessage;
    /** Admin only: share of completed gifts whose donor covered the fee, 0-100. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    private Integer feeCoveredPercent;

    public static CampaignDto toDto(Campaign campaign) {
        return CampaignDto.builder()
                .id(campaign.getId())
                .title(campaign.getTitle())
                .description(campaign.getDescription())
                .category(campaign.getCategory())
                .status(campaign.getStatus())
                .goalAmount(campaign.getGoalAmount())
                .raisedAmount(campaign.getRaisedAmount())
                .percentRaised(percentRaised(campaign.getRaisedAmount(), campaign.getGoalAmount()))
                .donorCount(campaign.getDonorCount())
                .startDate(campaign.getStartDate())
                .endDate(campaign.getEndDate())
                .createdBy(campaign.getCreatedBy() != null ?
                        AdminUserResponse.fromEntity(campaign.getCreatedBy()) : null)
                .publishedAt(campaign.getPublishedAt())
                .endedAt(campaign.getEndedAt())
                .createdAt(campaign.getCreatedAt())
                .updatedAt(campaign.getUpdatedAt())
                .showOnApp(campaign.isShowOnApp())
                .showOnWebsite(campaign.isShowOnWebsite())
                .showOnTv(campaign.isShowOnTv())
                .closeOnGoal(campaign.isCloseOnGoal())
                .suggestedAmounts(parseAmounts(campaign.getSuggestedAmounts()))
                .showRecentDonors(campaign.isShowRecentDonors())
                .thankYouMessage(campaign.getThankYouMessage())
                .build();
    }

    public static Integer percentRaised(BigDecimal raised, BigDecimal goal) {
        if (goal == null || goal.signum() <= 0) return null;
        BigDecimal r = raised == null ? BigDecimal.ZERO : raised;
        int pct = r.multiply(BigDecimal.valueOf(100)).divide(goal, 0, java.math.RoundingMode.FLOOR).intValue();
        return Math.max(0, Math.min(100, pct));
    }

    public static List<Integer> parseAmounts(String csv) {
        if (csv == null || csv.isBlank()) return List.of();
        return java.util.Arrays.stream(csv.split(","))
                .map(String::trim).filter(x -> !x.isEmpty())
                .map(Integer::valueOf).toList();
    }
}

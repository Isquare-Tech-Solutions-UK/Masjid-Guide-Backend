package com.masjidapp.dto.request;

import java.util.List;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.media.Schema;
import com.masjidapp.entity.CampaignStatus;
import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;

@Data
@NoArgsConstructor
public class CampaignUpdateRequest {
    @NotNull
    private String title;
    private String description;
    private String category;
    @NotNull
    private BigDecimal goalAmount;
    @NotNull
    private LocalDate startDate;
    private LocalDate endDate;
    private CampaignStatus status = CampaignStatus.draft;

    @Schema(description = "Show in the mobile app", defaultValue = "true")
    private Boolean showOnApp;

    @Schema(description = "Show on the masjid website", defaultValue = "true")
    private Boolean showOnWebsite;

    @Schema(description = "Show on Masjid TV with a QR code", defaultValue = "false")
    private Boolean showOnTv;

    @Schema(description = "Stop taking gifts once the goal is reached", defaultValue = "true")
    private Boolean closeOnGoal;

    @Schema(description = "Amount buttons in the app, whole pounds", example = "[25, 50, 100]")
    @Size(max = 6)
    private List<@Positive Integer> suggestedAmounts;

    @Schema(description = "Show recent donors (first name and initial) in the app", defaultValue = "true")
    private Boolean showRecentDonors;
}

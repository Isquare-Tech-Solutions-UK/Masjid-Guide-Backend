package com.masjidapp.controller.donation;

import com.masjidapp.dto.campaign.CampaignDto;
import com.masjidapp.dto.donation.DonationCreateRequest;
import com.masjidapp.dto.donation.DonationDto;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.repository.DonationRepository;
import com.masjidapp.service.DonationService;
import com.masjidapp.service.impl.CampaignDonationQueryService;
import com.masjidapp.tenant.CurrentMasjid;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/member")
@RequiredArgsConstructor
@Tag(name = "Donations", description = "Member donation and campaign donation APIs")
@SecurityRequirement(name = "apiKeyAuth")
public class DonationController {

    private final DonationService donationService;
    private final CampaignDonationQueryService campaignDonationQueryService;
    private final DonationRepository donationRepository;
    private final CurrentMasjid currentMasjid;

    @GetMapping("campaigns")
    @Operation(
            summary = "Get active and paused campaigns",
            description = "Returns a paginated list of active and paused campaigns available for member donations."
    )
    public ResponseEntity<ApiResponse<Map<String, Object>>> getActivePausedCampaigns(
            @io.swagger.v3.oas.annotations.Parameter(description = "Only campaigns shown on app, website or tv; all when left out")
            @org.springframework.web.bind.annotation.RequestParam(required = false) String channel,
            @ParameterObject @PageableDefault(page = 0, size = 5) Pageable pageable) {
        Page<CampaignDto> pageResult = campaignDonationQueryService.getActivePausedCampaigns(channel, pageable);
        Map<String, Object> data = new HashMap<>();
        data.put("content", pageResult.getContent());
        data.put("pagination", buildPagination(pageResult));
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @PostMapping("campaigns/{id}/donate")
    @Operation(
            summary = "Donate to a campaign",
            description = "Creates a donation for the specified campaign and returns information required to complete the payment."
    )
    public ResponseEntity<ApiResponse<Map<String, String>>> donateToCampaign(
            @PathVariable("id") String campaignId,
            @Valid @RequestBody DonationCreateRequest donationCreateRequest) {
        return ResponseEntity.ok(ApiResponse.success(donationService.donateToCampaign(campaignId, donationCreateRequest)));
    }

    @GetMapping("donations/summary")
    @Operation(
            summary = "This year's giving",
            description = "Total of completed donations and how many there were, from 1 January of the current year "
                    + "in the masjid's own time zone. The app shows it above the campaigns."
    )
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDonationSummary() {
        ZoneId zone = currentMasjid.zone();
        LocalDate firstOfYear = LocalDate.now(zone).withDayOfYear(1);
        Instant from = firstOfYear.atStartOfDay(zone).toInstant();
        Instant to = firstOfYear.plusYears(1).atStartOfDay(zone).toInstant();
        Map<String, Object> data = new HashMap<>();
        data.put("year", firstOfYear.getYear());
        data.put("raisedThisYear", donationRepository.sumCompletedBetween(from, to));
        data.put("donationsThisYear", donationRepository.countCompletedBetween(from, to));
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("donations/{id}/status")
    @Operation(
            summary = "Get donation status",
            description = "Returns a donation's current status (pending / completed / failed) and details. "
                    + "The mobile app polls this after payment to confirm the donation was settled by the Stripe webhook."
    )
    public ResponseEntity<ApiResponse<DonationDto>> getDonationStatus(@PathVariable("id") UUID donationId) {
        return ResponseEntity.ok(ApiResponse.success(donationService.getDonationStatus(donationId)));
    }

    @PostMapping("donations/{id}/cancel")
    @Operation(
            summary = "Cancel a pending donation",
            description = "Cancels the PaymentIntent for an unpaid donation — e.g. the donor closed the app or "
                    + "started over. No-op if already failed; rejected if the donation was already paid."
    )
    public ResponseEntity<ApiResponse<DonationDto>> cancelDonation(@PathVariable("id") UUID donationId) {
        return ResponseEntity.ok(ApiResponse.success(donationService.cancelPendingDonation(donationId)));
    }

    @GetMapping("campaigns/{id}/donations")
    @Operation(
            summary = "Get donations for a campaign",
            description = "Returns a paginated list of active donations for the specified campaign."
    )
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCampaignDonations(
            @PathVariable("id") UUID campaignId,
            @ParameterObject @PageableDefault(page = 0, size = 5) Pageable pageable) {
        Page<DonationDto> pageResult = campaignDonationQueryService.getCampaignActiveDonations(campaignId, pageable);
        Map<String, Object> data = new HashMap<>();
        data.put("content", pageResult.getContent());
        data.put("pagination", buildPagination(pageResult));
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    private Map<String, Object> buildPagination(Page<?> page) {
        Map<String, Object> pagination = new HashMap<>();
        pagination.put("page", page.getNumber());
        pagination.put("size", page.getSize());
        pagination.put("totalElements", page.getTotalElements());
        pagination.put("totalPages", page.getTotalPages());
        pagination.put("hasNext", page.hasNext());
        pagination.put("hasPrevious", page.hasPrevious());
        return pagination;
    }

}

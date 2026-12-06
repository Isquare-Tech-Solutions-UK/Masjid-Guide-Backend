package com.masjidapp.controller.campaign;

import java.util.List;
import java.time.Instant;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.entity.Donation;
import io.swagger.v3.oas.annotations.Parameter;
import org.springframework.web.bind.annotation.RequestParam;
import com.masjidapp.tenant.CurrentMasjid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import com.masjidapp.dto.campaign.CampaignDto;
import com.masjidapp.dto.donation.DonationDto;
import com.masjidapp.dto.request.CampaignCreateRequest;
import com.masjidapp.dto.request.CampaignUpdateRequest;
import com.masjidapp.dto.request.CampaignUpdateStatusRequest;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.entity.CampaignStatus;
import com.masjidapp.repository.CampaignRepository;
import com.masjidapp.repository.DonationRepository;
import com.masjidapp.service.CampaignService;
import com.masjidapp.service.impl.CampaignDonationQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/campaigns")
@RequiredArgsConstructor
@Tag(name = "Campaigns (Admin)", description = "Admin APIs for managing donation campaigns")
@SecurityRequirement(name = "bearerAuth")
public class CampaignController {

    private final CampaignService campaignService;
    private final CampaignDonationQueryService campaignDonationQueryService;
    private final CampaignRepository campaignRepository;
    private final DonationRepository donationRepository;
    private final CurrentMasjid currentMasjid;

    @GetMapping("stats")
    @Operation(summary = "Get campaign dashboard stats",
            description = "Months are calendar months in the masjid's own time zone. Donation counts stand in for donors, "
                    + "since a donor who gives twice can't be told apart from two donors.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCampaignStats() {
        ZoneId zone = currentMasjid.zone();
        LocalDate firstOfMonth = LocalDate.now(zone).withDayOfMonth(1);
        Instant thisMonth = firstOfMonth.atStartOfDay(zone).toInstant();
        Instant nextMonth = firstOfMonth.plusMonths(1).atStartOfDay(zone).toInstant();
        Instant lastMonth = firstOfMonth.minusMonths(1).atStartOfDay(zone).toInstant();
        List<CampaignStatus> live = List.of(CampaignStatus.active, CampaignStatus.paused);

        Map<String, Object> stats = new HashMap<>();
        long liveCampaigns = campaignRepository.countByStatus(CampaignStatus.active) + campaignRepository.countByStatus(CampaignStatus.paused);
        stats.put("activeCampaigns", liveCampaigns);
        stats.put("liveCampaigns", liveCampaigns);
        stats.put("endingThisMonth", campaignRepository.countEndingBetween(live, firstOfMonth, firstOfMonth.plusMonths(1)));
        stats.put("totalDonors", donationRepository.countAllCompleted());
        stats.put("donationCount", donationRepository.countAllCompleted());
        stats.put("totalRaised", donationRepository.sumAllCompleted());
        stats.put("raisedThisMonth", donationRepository.sumCompletedBetween(thisMonth, nextMonth));
        stats.put("raisedLastMonth", donationRepository.sumCompletedBetween(lastMonth, thisMonth));
        stats.put("donorsThisMonth", donationRepository.countCompletedBetween(thisMonth, nextMonth));
        stats.put("donorsLastMonth", donationRepository.countCompletedBetween(lastMonth, thisMonth));
        return ResponseEntity.ok(ApiResponse.success(stats));
    }

    @GetMapping("counts")
    @Operation(summary = "Campaign counts for the filter tabs", description = "all, active (incl. paused), draft, completed, ended (closed early).")
    public ResponseEntity<ApiResponse<Map<String, Long>>> getCampaignCounts(@RequestParam(required = false) String search) {
        return ResponseEntity.ok(ApiResponse.success(campaignService.countAdminCampaigns(search)));
    }

    @GetMapping("donations/report")
    @Operation(summary = "Donations report rows",
            description = "Successful donations completed between from and to (inclusive days, masjid time), oldest first. "
                    + "Anonymous donors are always shown as Anonymous; includeNames=false hides every name.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDonationsReport(
            @RequestParam LocalDate from,
            @RequestParam LocalDate to,
            @RequestParam(required = false) UUID campaignId,
            @RequestParam(defaultValue = "true") boolean includeNames) {
        if (to.isBefore(from)) {
            throw new MARequestException("The end date can't be before the start date.");
        }
        if (from.plusYears(5).isBefore(to)) {
            throw new MARequestException("Pick five years or less.");
        }
        ZoneId zone = currentMasjid.zone();
        Instant start = from.atStartOfDay(zone).toInstant();
        Instant end = to.plusDays(1).atStartOfDay(zone).toInstant();
        List<Donation> rows = campaignId == null
                ? donationRepository.findCompletedBetween(start, end)
                : donationRepository.findCompletedBetweenForCampaign(campaignId, start, end);
        List<DonationDto> content = rows.stream().map(d -> {
            DonationDto dto = DonationDto.toPublicDto(d);
            if (!includeNames && !d.isAnonymous()) dto.setDonorName(null);
            return dto;
        }).toList();
        BigDecimal total = rows.stream().map(Donation::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
        Map<String, Object> data = new HashMap<>();
        data.put("content", content);
        data.put("count", content.size());
        data.put("total", total);
        data.put("timeZone", zone.getId());
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping
    @Operation(
            summary = "Get all campaigns",
            description = "Returns a paginated list of all campaigns for administration."
    )
    public ResponseEntity<ApiResponse<Map<String, Object>>> getAllCampaigns(
            @Parameter(description = "active (incl. paused), draft, completed or ended; all when left out")
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @ParameterObject @PageableDefault(page = 0, size = 5) Pageable pageable) {
        Page<CampaignDto> pageResult = campaignService.getAdminCampaigns(status, search, pageable);
        Map<String, Object> data = new HashMap<>();
        data.put("content", pageResult.getContent());
        data.put("pagination", buildPagination(pageResult));
        return ResponseEntity.ok(ApiResponse.success(data));
    }

    @GetMapping("{id}")
    @Operation(
            summary = "Get campaign by ID",
            description = "Returns details of a single campaign identified by its ID."
    )
    public ResponseEntity<ApiResponse<CampaignDto>> getCampaign(@PathVariable("id") UUID id) {
        return ResponseEntity.ok(ApiResponse.success(campaignService.getCampaignById(id)));
    }

    @PostMapping
    @Operation(
            summary = "Create a new campaign",
            description = "Creates a new campaign with the provided details."
    )
    public ResponseEntity<ApiResponse<CampaignDto>> createCampaign(
            @Valid @RequestBody CampaignCreateRequest campaignCreateRequest) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(campaignService.createCampaign(campaignCreateRequest)));
    }

    @PutMapping("{id}")
    @Operation(
            summary = "Update a campaign",
            description = "Updates an existing campaign with the provided details."
    )
    public ResponseEntity<ApiResponse<CampaignDto>> updateCampaign(
            @PathVariable("id") UUID id,
            @Valid @RequestBody CampaignUpdateRequest campaignUpdateRequest) {
        return ResponseEntity.ok(ApiResponse.success(campaignService.updateCampaign(id, campaignUpdateRequest)));
    }

    @PatchMapping("{id}/status")
    @Operation(
            summary = "Update campaign status",
            description = "Updates the status of a campaign (e.g., active, paused, completed)."
    )
    public ResponseEntity<ApiResponse<CampaignDto>> updateCampaignStatus(
            @PathVariable("id") UUID id,
            @Valid @RequestBody CampaignUpdateStatusRequest campaignUpdateStatusRequest) {
        return ResponseEntity.ok(ApiResponse.success(campaignService.updateCampaignStatus(id, campaignUpdateStatusRequest)));
    }

    @DeleteMapping("{id}")
    @Operation(
            summary = "Delete a draft campaign",
            description = "Permanently deletes a campaign that is in draft status."
    )
    public ResponseEntity<ApiResponse<Void>> deleteDraftCampaign(@PathVariable("id") UUID id) {
        campaignService.deleteDraftCampaign(id);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @GetMapping("{id}/donations")
    @Operation(
            summary = "Get campaign donation summary",
            description = "Returns a paginated summary of donations for the specified campaign."
    )
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCampaignDonationSummary(
            @PathVariable("id") UUID id,
            @Parameter(description = "Find named donors by name; anonymous donors never match")
            @RequestParam(required = false) String search,
            @ParameterObject @PageableDefault(page = 0, size = 10) Pageable pageable) {
        Page<DonationDto> pageResult = campaignDonationQueryService.getCampaignDonationSummary(id, search, pageable);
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

package com.masjidapp.service.impl;

import java.time.LocalDate;
import java.util.Map;
import java.util.Locale;
import java.util.LinkedHashMap;
import java.util.EnumMap;
import org.springframework.data.domain.PageRequest;
import com.masjidapp.dto.campaign.CampaignDto;
import com.masjidapp.dto.request.CampaignCreateRequest;
import com.masjidapp.dto.request.CampaignUpdateRequest;
import com.masjidapp.dto.request.CampaignUpdateStatusRequest;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Campaign;
import com.masjidapp.entity.CampaignStatus;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.CampaignRepository;
import com.masjidapp.repository.DonationRepository;
import com.masjidapp.security.SecurityUtil;
import com.masjidapp.push.PushTopic;
import com.masjidapp.service.CampaignService;
import com.masjidapp.service.FcmService;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class CampaignServiceImpl implements CampaignService {

    private final CampaignRepository campaignRepository;
    private final DonationRepository donationRepository;
    private final SecurityUtil securityUtil;
    private final AdminUserRepository adminUserRepository;
    private final FcmService fcmService;

    @Override
    public Page<CampaignDto> getAllCampaigns(Pageable pageable) {

        log.info("Fetching all active campaigns");
        Page<Campaign> campaigns = campaignRepository.findByOrderByStartDateDescEndDateAsc(pageable);
        return campaigns.map(this::toDtoWithComputedStats);
    }

    @Override
    public CampaignDto getCampaignById(UUID id) {

        log.info("Fetching campaign with id: {}", id);
        Campaign campaign = Optional.of(id).flatMap(campaignRepository::findById
        ).orElseThrow(() -> new ResourceNotFoundException("Campaign not found with id: " + id));

        return toDtoWithComputedStats(campaign);
    }

    @Override
    public Page<CampaignDto> getAdminCampaigns(String filter, String search, Pageable pageable) {
        Pageable unsorted = PageRequest.of(pageable.getPageNumber(), pageable.getPageSize());
        return campaignRepository.searchAdmin(statusesFor(filter), likePattern(search), unsorted)
                .map(this::toDtoWithComputedStats);
    }

    @Override
    public Map<String, Long> countAdminCampaigns(String search) {
        Map<CampaignStatus, Long> byStatus = new EnumMap<>(CampaignStatus.class);
        for (Object[] row : campaignRepository.countByStatusMatching(likePattern(search))) {
            byStatus.put((CampaignStatus) row[0], (Long) row[1]);
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("all", byStatus.values().stream().mapToLong(Long::longValue).sum());
        counts.put("active", byStatus.getOrDefault(CampaignStatus.active, 0L) + byStatus.getOrDefault(CampaignStatus.paused, 0L));
        counts.put("draft", byStatus.getOrDefault(CampaignStatus.draft, 0L));
        counts.put("completed", byStatus.getOrDefault(CampaignStatus.completed, 0L));
        counts.put("ended", byStatus.getOrDefault(CampaignStatus.cancelled, 0L));
        return counts;
    }

    static List<CampaignStatus> statusesFor(String filter) {
        if (filter == null || filter.isBlank() || filter.equals("all")) return List.of(CampaignStatus.values());
        return switch (filter) {
            case "active" -> List.of(CampaignStatus.active, CampaignStatus.paused);
            case "draft" -> List.of(CampaignStatus.draft);
            case "completed" -> List.of(CampaignStatus.completed);
            case "ended" -> List.of(CampaignStatus.cancelled);
            default -> throw new MARequestException("Unknown campaign filter: " + filter);
        };
    }

    static String likePattern(String search) {
        String q = search == null ? "" : search.trim().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return "%" + q + "%";
    }

    private CampaignDto toDtoWithComputedStats(Campaign campaign) {
        BigDecimal computedRaised = donationRepository.sumCompletedAmountsByCampaignId(campaign.getId());
        long computedDonorCount = donationRepository.countCompletedByCampaignId(campaign.getId());
        CampaignDto dto = CampaignDto.toDto(campaign);
        dto.setRaisedAmount(computedRaised);
        dto.setDonorCount((int) computedDonorCount);
        if (computedDonorCount > 0) {
            long covered = donationRepository.countCompletedCoverFeeByCampaignId(campaign.getId());
            dto.setFeeCoveredPercent((int) Math.round(covered * 100.0 / computedDonorCount));
        }
        return dto;
    }

    /** Apply the display options that both create and update take; null keeps the current value. */
    private static void applyOptions(Campaign c, Boolean app, Boolean website, Boolean tv, Boolean closeOnGoal,
                                     List<Integer> amounts, Boolean recentDonors) {
        if (app != null) c.setShowOnApp(app);
        if (website != null) c.setShowOnWebsite(website);
        if (tv != null) c.setShowOnTv(tv);
        if (!c.isShowOnApp() && !c.isShowOnWebsite() && !c.isShowOnTv()) {
            throw new MARequestException("Choose at least one place to show the campaign.");
        }
        if (closeOnGoal != null) c.setCloseOnGoal(closeOnGoal);
        if (amounts != null) {
            c.setSuggestedAmounts(amounts.stream().distinct().sorted().map(String::valueOf)
                    .collect(java.util.stream.Collectors.joining(",")));
        }
        if (recentDonors != null) c.setShowRecentDonors(recentDonors);
    }

    private static void checkDescription(String description) {
        if (description == null || description.isBlank()) {
            throw new MARequestException("Say why it matters: two or three sentences on what the money pays for.");
        }
    }

    private static void checkDates(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new MARequestException("The end date can't be before the start date.");
        }
    }

    @Override
    public CampaignDto createCampaign(CampaignCreateRequest request) {

        log.info("Creating new campaign with title: {}", request.getTitle());
        try {
            Campaign.CampaignBuilder campaignBuilder = Campaign.builder()
                    .title(request.getTitle())
                    .description(request.getDescription())
                    .category(request.getCategory())
                    .goalAmount(request.getGoalAmount())
                    .raisedAmount(BigDecimal.ZERO)
                    .startDate(request.getStartDate())
                    .endDate(request.getEndDate())
                    .createdAt(Instant.now());

            if(CampaignStatus.active.name().equalsIgnoreCase(request.getStatus().name())) {
                campaignBuilder.status(CampaignStatus.active);
                campaignBuilder.publishedAt(Instant.now());
            } else {
                campaignBuilder.status(CampaignStatus.draft);
            }

            checkDescription(request.getDescription());
            checkDates(request.getStartDate(), request.getEndDate());
            AdminUser adminUser = Optional.of(securityUtil.getUserName())
                    .flatMap(adminUserRepository::findByEmail)
                    .orElseThrow(() -> new ResourceNotFoundException("User not found"));
            campaignBuilder.createdBy(adminUser);

            Campaign campaign = campaignBuilder.build();
            applyOptions(campaign, request.getShowOnApp(), request.getShowOnWebsite(), request.getShowOnTv(),
                    request.getCloseOnGoal(), request.getSuggestedAmounts(), request.getShowRecentDonors());
            Campaign saved = campaignRepository.save(campaign);
            log.info("Campaign created with id: {}", saved.getId());
            notifyAppIfNewlyLive(saved, false);
            return CampaignDto.toDto(saved);
        } catch (MARequestException e) {
            throw e;
        } catch (Exception e) {
            throw new MARequestException("Failed to create campaign: " + e.getMessage(), e);
        }
    }

    @Transactional
    @Override
    public CampaignDto updateCampaign(UUID id, CampaignUpdateRequest request) {

        log.info("Updating campaign with id: {}", id);
        Campaign campaign = Optional.of(id).flatMap(campaignRepository::findById
        ).orElseThrow(() -> new ResourceNotFoundException("Campaign not found with id: " + id));

        if(campaign.getStatus() == CampaignStatus.cancelled || campaign.getStatus() == CampaignStatus.completed) {
            throw new MARequestException("Cannot update a campaign that is cancelled or completed");
        }

        if ((campaign.getStatus() == CampaignStatus.active || campaign.getStatus() == CampaignStatus.paused)
                && request.getStatus() == CampaignStatus.draft) {
            throw new MARequestException("Cannot change status from active/paused to draft");
        }

        boolean wasPublished = campaign.getStatus() != CampaignStatus.draft;

        if (campaign.getStatus() == CampaignStatus.active && campaign.getGoalAmount().compareTo(request.getGoalAmount()) != 0 &&
                (campaign.getRaisedAmount() != null && campaign.getRaisedAmount().compareTo(request.getGoalAmount()) >= 0)) {
            throw new MARequestException("The new goal amount cannot be less than or equal to the raised amount for an active campaign");
        }

        if (campaign.getStatus() == CampaignStatus.draft && request.getStatus() == CampaignStatus.active) {
            campaign.setPublishedAt(Instant.now());
        } else if (request.getStatus() == CampaignStatus.completed || request.getStatus() == CampaignStatus.cancelled) {
            campaign.setEndedAt(Instant.now());
        }

        campaign.setTitle(request.getTitle());
        campaign.setDescription(request.getDescription());
        campaign.setCategory(request.getCategory());
        campaign.setGoalAmount(request.getGoalAmount());
        checkDescription(request.getDescription());
        checkDates(request.getStartDate(), request.getEndDate());
        campaign.setStartDate(request.getStartDate());
        campaign.setEndDate(request.getEndDate());
        applyOptions(campaign, request.getShowOnApp(), request.getShowOnWebsite(), request.getShowOnTv(),
                request.getCloseOnGoal(), request.getSuggestedAmounts(), request.getShowRecentDonors());
        campaign.setStatus(request.getStatus());
        campaign.setUpdatedAt(Instant.now());
        notifyAppIfNewlyLive(campaign, wasPublished);
        return toDtoWithComputedStats(campaign);
    }

    @Override
    @Transactional
    public CampaignDto updateCampaignStatus(UUID id, CampaignUpdateStatusRequest request) {

        log.info("Updating campaign status with id: {}", id);
        Campaign campaign = Optional.of(id).flatMap(campaignRepository::findById
        ).orElseThrow(() -> new ResourceNotFoundException("Campaign not found with id: " + id));

        if(campaign.getStatus() == CampaignStatus.cancelled || campaign.getStatus() == CampaignStatus.completed) {
            throw new MARequestException("Cannot update a campaign that is cancelled or completed");
        }

        if ((campaign.getStatus() == CampaignStatus.active || campaign.getStatus() == CampaignStatus.paused)
                && request.getStatus() == CampaignStatus.draft) {
            throw new MARequestException("Cannot change status from active/paused to draft");
        }

        if (campaign.getStatus() == CampaignStatus.draft && request.getStatus() == CampaignStatus.active) {
            campaign.setPublishedAt(Instant.now());
        } else if (request.getStatus() == CampaignStatus.completed || request.getStatus() == CampaignStatus.cancelled) {
            campaign.setEndedAt(Instant.now());
        }

        boolean wasPublished = campaign.getStatus() != CampaignStatus.draft;

        if (request.getStatus() == CampaignStatus.cancelled || request.getStatus() == CampaignStatus.completed) {
            String thanks = request.getThankYouMessage();
            campaign.setThankYouMessage(thanks == null || thanks.isBlank() ? null : thanks.trim());
        }
        campaign.setStatus(request.getStatus());
        campaign.setUpdatedAt(Instant.now());
        campaignRepository.save(campaign);
        notifyAppIfNewlyLive(campaign, wasPublished);
        return toDtoWithComputedStats(campaign);
    }

    /** Longest push body; the rest of the description is in the app. */
    static final int PUSH_BODY_LIMIT = 140;

    /**
     * Tells the masjid's app users about a new appeal: one push on the announcements topic
     * (the "general announcements" alert in the app) when a campaign goes live for the first
     * time, either created active or moved from draft to active, and is shown in the app.
     * Resuming a paused appeal or editing a live one sends nothing. Sent once the save has
     * committed; a failed send is only logged by {@link FcmService}.
     */
    private void notifyAppIfNewlyLive(Campaign campaign, boolean wasPublished) {
        if (wasPublished || campaign.getStatus() != CampaignStatus.active || !campaign.isShowOnApp()) {
            return;
        }
        String topic = PushTopic.ANNOUNCEMENTS.forCurrentMasjid();
        String title = "New appeal: " + campaign.getTitle();
        String body = pushBody(campaign.getDescription());
        Map<String, String> data = Map.of("type", "campaign", "id", campaign.getId().toString());
        Runnable send = () -> {
            fcmService.sendToTopic(topic, title, body, data);
            log.info("New campaign push sent. id={}", campaign.getId());
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                send.run();
            }
        });
    }

    /** The description as one line, cut at a word near {@link #PUSH_BODY_LIMIT}. */
    static String pushBody(String description) {
        String text = description == null ? "" : description.replaceAll("<[^>]*>", " ").replaceAll("\\s+", " ").trim();
        if (text.isEmpty()) {
            return "Tap to read more and donate.";
        }
        if (text.length() <= PUSH_BODY_LIMIT) {
            return text;
        }
        int cut = text.lastIndexOf(' ', PUSH_BODY_LIMIT - 1);
        return text.substring(0, cut > PUSH_BODY_LIMIT / 2 ? cut : PUSH_BODY_LIMIT - 1).trim() + "…";
    }

    @Override
    @Transactional
    public void deleteDraftCampaign(UUID id) {
        log.info("Deleting draft campaign with id: {}", id);
        Campaign campaign = campaignRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Campaign not found with id: " + id));
        if (campaign.getStatus() != CampaignStatus.draft) {
            throw new MARequestException("Only draft campaigns can be deleted");
        }
        campaignRepository.delete(campaign);
        log.info("Draft campaign deleted with id: {}", id);
    }

}

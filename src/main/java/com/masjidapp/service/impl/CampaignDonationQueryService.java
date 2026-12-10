package com.masjidapp.service.impl;

import com.masjidapp.dto.campaign.CampaignDto;
import com.masjidapp.dto.donation.DonationDto;
import com.masjidapp.entity.CampaignStatus;
import com.masjidapp.entity.Donation;
import com.masjidapp.entity.DonationStatus;
import com.masjidapp.repository.CampaignRepository;
import com.masjidapp.repository.DonationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CampaignDonationQueryService {

    private final CampaignRepository campaignRepository;
    private final DonationRepository donationRepository;

    public Page<CampaignDto> getActivePausedCampaigns(Pageable pageable) {
        return getActivePausedCampaigns(null, pageable);
    }

    /** Live campaigns for one place they show: app, website or tv (all when null). */
    public Page<CampaignDto> getActivePausedCampaigns(String channel, Pageable pageable) {
        List<CampaignStatus> live = List.of(CampaignStatus.active, CampaignStatus.paused);
        if (channel == null || channel.isBlank()) {
            return campaignRepository.findByStatusInOrderByStartDateDescEndDateAsc(pageable, live).map(this::withDonationTotals);
        }
        Page<com.masjidapp.entity.Campaign> page = switch (channel) {
            case "app" -> campaignRepository.findByStatusInAndShowOnAppTrueOrderByStartDateDescEndDateAsc(live, pageable);
            case "website" -> campaignRepository.findByStatusInAndShowOnWebsiteTrueOrderByStartDateDescEndDateAsc(live, pageable);
            case "tv" -> campaignRepository.findByStatusInAndShowOnTvTrueOrderByStartDateDescEndDateAsc(live, pageable);
            default -> throw new com.masjidapp.exception.MARequestException("Unknown channel: " + channel);
        };
        return page.map(this::withDonationTotals);
    }

    /**
     * Raised and donor totals from completed donations, as the admin shows them,
     * so the app, website and TV always agree with admin.
     */
    private CampaignDto withDonationTotals(com.masjidapp.entity.Campaign campaign) {
        CampaignDto dto = CampaignDto.toDto(campaign);
        dto.setRaisedAmount(donationRepository.sumCompletedAmountsByCampaignId(campaign.getId()));
        dto.setDonorCount((int) donationRepository.countCompletedByCampaignId(campaign.getId()));
        return dto;
    }

    public Page<DonationDto> getCampaignDonationSummary(UUID uuid, String search, Pageable pageable) {
        Page<Donation> donations = search == null || search.isBlank()
                ? donationRepository.findByCampaignId(uuid, newestFirst(pageable))
                : donationRepository.searchNamedByCampaignId(uuid, CampaignServiceImpl.likePattern(search), newestFirst(pageable));
        return donations.map(DonationDto::toDto);
    }

    public Page<DonationDto> getCampaignActiveDonations(UUID id, Pageable pageable) {
        // Member-facing list — anonymise donors who chose to donate anonymously.
        return donationRepository.findByCampaignIdAndStatus(id, DonationStatus.completed, newestFirst(pageable))
                .map(DonationDto::toPublicDto);
    }

    /** Force donation history to be sorted by creation date, newest first. */
    private Pageable newestFirst(Pageable pageable) {
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(),
                Sort.by(Sort.Direction.DESC, "createdAt"));
    }

}

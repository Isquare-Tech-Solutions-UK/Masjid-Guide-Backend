package com.masjidapp.service.impl;

import com.masjidapp.dto.donation.DonationCreateRequest;
import com.masjidapp.dto.donation.DonationDto;
import com.masjidapp.entity.Campaign;
import com.masjidapp.entity.CampaignStatus;
import com.masjidapp.entity.Donation;
import com.masjidapp.entity.DonationStatus;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.CampaignRepository;
import com.masjidapp.repository.DonationRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.service.DonationService;
import com.stripe.exception.StripeException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class DonationServiceImpl implements DonationService {

    private final DonationRepository donationRepository;
    private final CampaignRepository campaignRepository;
    private final SettingsRepository settingsRepository;
    private final StripeServiceImpl stripeService;
    private final com.masjidapp.service.StripeAccountService stripeAccountService;
    private final com.masjidapp.adminnotifications.AdminNotificationService adminNotifications;

    @Override
    @Transactional
    public Map<String, String> donateToCampaign(String campaignId, DonationCreateRequest donationCreateRequest) {
        MasjidSettings settings = settingsRepository.findByMasjidId(TenantContext.requireMasjidId())
                .orElseThrow(() -> new MARequestException("Masjid settings not configured"));
        com.masjidapp.service.StripeAccountService.StripeAccess access = stripeAccountService.access(settings)
                .orElseThrow(() -> new MARequestException("This masjid isn’t taking online donations yet."));

        try {
            Campaign campaign = campaignRepository.findById(UUID.fromString(campaignId))
                    .orElseThrow(() -> new ResourceNotFoundException("Campaign not found with id: " + campaignId));
            if (campaign.getStatus() != CampaignStatus.active) {
                throw new MARequestException("This campaign isn't taking donations any more.");
            }
            boolean anonymous = settings.isDonationsAnonymous() && Boolean.TRUE.equals(donationCreateRequest.getIsAnonymous());
            boolean coverFee = settings.isDonationsCoverFee() && !Boolean.FALSE.equals(donationCreateRequest.getCoverFee());
            Donation donation = Donation.builder()
                    .donorName(donationCreateRequest.getDonorName())
                    .campaign(campaign)
                    .amount(donationCreateRequest.getAmount())
                    .processingFee(BigDecimal.ZERO)
                    .totalCharged(donationCreateRequest.getAmount())
                    .anonymous(anonymous)
                    // When the donor covers the fee the charge is grossed up so the charity receives the full amount.
                    .coverFee(coverFee)
                    .createdAt(Instant.now())
                    .build();

            Donation saved = donationRepository.save(donation);
            Map<String, String> paymentInfo = stripeService.createPaymentIntent(
                    saved.getId(), campaignId, campaign.getTitle(), access, saved.getAmount(), coverFee,
                    donationCreateRequest.getDonorEmail());

            saved.setStripePaymentIntentId(paymentInfo.get("paymentIntentId"));
            saved.setCurrency(paymentInfo.get("currency"));
            saved.setProcessingFee(new BigDecimal(paymentInfo.get("processingFee")));
            saved.setTotalCharged(new BigDecimal(paymentInfo.get("totalCharged")));

            // Response for the mobile app's Stripe Payment Sheet. "paymentToken" is the
            // PaymentIntent client secret (renamed to avoid confusion with the Stripe secret key).
            Map<String, String> response = new HashMap<>();
            response.put("donationId", saved.getId().toString());
            response.put("paymentToken", paymentInfo.get("clientSecret"));
            response.put("publishableKey", access.publishableKey());
            // Direct charge on the masjid's connected account: the client starts Stripe with this account.
            if (access.stripeAccountId() != null) {
                response.put("stripeAccountId", access.stripeAccountId());
            }
            response.put("amount", saved.getAmount().toString());
            response.put("processingFee", paymentInfo.get("processingFee"));
            response.put("totalCharged", paymentInfo.get("totalCharged"));
            response.put("currency", paymentInfo.get("currency"));
            return response;
        } catch (StripeException | RuntimeException e) {
            log.error("Donation creation failed: {}", e.getMessage(), e);
            throw new MARequestException("Error in create donation: " + e.getMessage(), e);
        }
    }

    @Override
    public DonationDto getDonationStatus(UUID donationId) {
        return donationRepository.findById(donationId).map(DonationDto::toDto)
                .orElseThrow(() -> new ResourceNotFoundException("Donation not found with id: " + donationId));
    }

    @Transactional
    @Override
    public void updateCampaignDonationStatus(String donationId, String campaignId, BigDecimal amount) {
        log.info("Updating donation: {}", donationId);

        int updated = donationRepository.markCompletedIfNotAlready(UUID.fromString(donationId));
        if (updated == 0) {
            log.info("Donation already processed: {}", donationId);
            return;
        }
        campaignRepository.incrementCampaign(
                UUID.fromString(campaignId),
                amount
        );
        closeIfGoalReached(UUID.fromString(campaignId));
        noteMilestone(UUID.fromString(campaignId));
    }

    /** Tells the admins once when a campaign passes half its goal, and once when it reaches it. */
    private void noteMilestone(UUID campaignId) {
        campaignRepository.findById(campaignId).ifPresent(campaign -> {
            BigDecimal goal = campaign.getGoalAmount();
            if (goal == null || goal.signum() <= 0) {
                return;
            }
            BigDecimal raised = donationRepository.sumCompletedAmountsByCampaignId(campaignId);
            String money = "£" + raised.setScale(0, java.math.RoundingMode.DOWN).toPlainString()
                    + " of £" + goal.setScale(0, java.math.RoundingMode.DOWN).toPlainString();
            if (raised.compareTo(goal) >= 0) {
                adminNotifications.recordOnce(com.masjidapp.adminnotifications.AdminNotificationService.CAMPAIGN_MILESTONE,
                        campaign.getTitle() + " reached its goal",
                        money + " raised. Thank your donors with an announcement.", campaignId);
            } else if (raised.multiply(BigDecimal.valueOf(2)).compareTo(goal) >= 0) {
                adminNotifications.recordOnce(com.masjidapp.adminnotifications.AdminNotificationService.CAMPAIGN_MILESTONE,
                        campaign.getTitle() + " is halfway there",
                        money + " raised so far.", campaignId);
            }
        });
    }

    /** A campaign set to close on its goal stops taking gifts once completed donations reach it. */
    private void closeIfGoalReached(UUID campaignId) {
        campaignRepository.findById(campaignId).ifPresent(campaign -> {
            if (!campaign.isCloseOnGoal() || campaign.getStatus() != CampaignStatus.active
                    || campaign.getGoalAmount() == null) {
                return;
            }
            BigDecimal raised = donationRepository.sumCompletedAmountsByCampaignId(campaignId);
            if (raised.compareTo(campaign.getGoalAmount()) >= 0) {
                campaign.setStatus(CampaignStatus.completed);
                campaign.setEndedAt(Instant.now());
                campaign.setUpdatedAt(Instant.now());
                campaignRepository.save(campaign);
                log.info("Campaign {} reached its goal and closed", campaignId);
            }
        });
    }

    @Override
    @Transactional
    public void updateActualStripeFee(String donationId, BigDecimal actualFee, String paymentMethod) {
        donationRepository.findById(UUID.fromString(donationId)).ifPresent(donation -> {
            donation.setProcessingFee(actualFee);
            donation.setTotalCharged(donation.getAmount().add(actualFee));
            if (paymentMethod != null) donation.setPaymentMethod(paymentMethod);
            donation.setUpdatedAt(Instant.now());
            log.info("Updated actual Stripe fee for donation {}: fee={}", donationId, actualFee);
        });
    }

    @Override
    @Transactional
    public void updateDonationStatus(String donationId) {
        Donation donation = Optional.of(donationId)
                .map(UUID::fromString)
                .flatMap(donationRepository::findById)
                .orElse(null);
        if (donation != null && donation.getStatus() != DonationStatus.completed) {
            donation.setStatus(DonationStatus.failed);
            donation.setCompletedAt(Instant.now());
            donation.setUpdatedAt(Instant.now());
        }
    }

    @Override
    @Transactional
    public DonationDto cancelPendingDonation(UUID donationId) {
        Donation donation = donationRepository.findById(donationId)
                .orElseThrow(() -> new ResourceNotFoundException("Donation not found with id: " + donationId));

        if (donation.getStatus() == DonationStatus.completed) {
            throw new MARequestException("This donation has already been paid and cannot be canceled");
        }
        if (donation.getStatus() == DonationStatus.failed) {
            return DonationDto.toDto(donation); // already terminal — idempotent
        }

        String paymentIntentId = donation.getStripePaymentIntentId();
        if (paymentIntentId != null) {
            com.masjidapp.service.StripeAccountService.StripeAccess access = stripeAccountService.access().orElse(null);
            if (access != null) {
                try {
                    String piStatus = stripeService.cancelPaymentIntent(paymentIntentId, access);
                    if ("succeeded".equals(piStatus) || "processing".equals(piStatus)) {
                        // Paid between create and cancel — don't fail it; let the succeeded webhook complete it.
                        throw new MARequestException("This donation has already been paid and cannot be canceled");
                    }
                } catch (StripeException e) {
                    log.error("Failed to cancel PaymentIntent {} for donation {}: {}",
                            paymentIntentId, donationId, e.getMessage());
                    throw new MARequestException("Could not cancel the donation with Stripe. Please try again.");
                }
            }
        }

        donation.setStatus(DonationStatus.failed);
        donation.setCompletedAt(Instant.now());
        donation.setUpdatedAt(Instant.now());
        log.info("Donation canceled (abandoned): {}", donationId);
        return DonationDto.toDto(donation);
    }

}

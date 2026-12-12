package com.masjidapp.service.impl;

import com.masjidapp.validation.UkFormats;
import com.masjidapp.dto.request.UpdateMasjidSettingsRequest;
import com.masjidapp.dto.request.UpdatePaymentSettingsRequest;
import com.masjidapp.dto.response.MasjidSettingsResponse;
import com.masjidapp.dto.response.MemberMasjidInfoResponse;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.service.S3Service;
import com.masjidapp.service.SettingsService;
import com.masjidapp.service.StripeAccountService;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class SettingsServiceImpl implements SettingsService {

    private final SettingsRepository settingsRepository;
    private final StripeAccountService stripeAccountService;
    private final S3Service s3Service;
    private final MasjidRepository masjidRepository;
    private final com.masjidapp.config.StripeConfig stripeConfig;

    @Value("${app.links.website-domain:masjidguide.com}")
    private String websiteDomain;

    /** Local testing: every masjid's website is at this address instead of its subdomain. */
    @Value("${app.links.website-url:}")
    private String websiteUrlOverride;

    /** Most services or facilities a masjid can add of its own, and the longest name of one. */
    static final int MAX_OTHER = 12;
    static final int MAX_OTHER_LENGTH = 40;
    static final int MIN_LOGO_SIZE = 1024;
    static final long MAX_LOGO_BYTES = 5L * 1024 * 1024;

    private MasjidSettings getSettingsEntity() {
        // Hibernate limits this to the current masjid's row (one per masjid).
        return settingsRepository.findByMasjidId(TenantContext.requireMasjidId())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid settings not found"));
    }

    @Override
    @Transactional(readOnly = true)
    public MasjidSettingsResponse getSettings() {
        MasjidSettings settings = getSettingsEntity();
        log.info("Retrieved masjid settings: id={}", settings.getId());
        MasjidSettingsResponse response = MasjidSettingsResponse.fromEntity(settings);
        response.setStripe(stripeAccountService.getStatus());
        return response;
    }

    @Override
    @Transactional
    public MasjidSettingsResponse updateSettings(UpdateMasjidSettingsRequest request) {
        MasjidSettings settings = getSettingsEntity();

        settings.setName(request.getName().trim());
        settings.setOrganisation(blankToNull(request.getOrganisation()));
        settings.setAbout(blankToNull(request.getAbout()));
        // Left out (null) keeps it: My Masjid doesn't show it, onboarding step 1 does.
        if (request.getCharityNumber() != null) settings.setCharityNumber(blankToNull(request.getCharityNumber()));

        if (request.getAddress() != null) {
            request.getAddress().setPostcode(UkFormats.normalizePostcode(request.getAddress().getPostcode()));
            settings.setAddress(request.getAddress());
        }
        if (request.getContact() != null) {
            request.getContact().setPhone(UkFormats.normalizePhone(request.getContact().getPhone()));
            settings.setContact(request.getContact());
        }
        if (request.getLocation() != null) settings.setLocation(request.getLocation());
        if (request.getCapacity() != null) settings.setCapacity(request.getCapacity());
        if (request.getServices() != null) {
            request.getServices().setOther(cleanOther(request.getServices().getOther(), "services"));
            settings.setServices(request.getServices());
        }
        if (request.getFacilities() != null) {
            request.getFacilities().setOther(cleanOther(request.getFacilities().getOther(), "facilities"));
            settings.setFacilities(request.getFacilities());
        }

        MasjidSettings saved = settingsRepository.save(settings);
        log.info("Updated masjid settings: id={}", saved.getId());
        return MasjidSettingsResponse.fromEntity(saved);
    }

    @Override
    @Transactional
    public MasjidSettingsResponse updatePaymentSettings(UpdatePaymentSettingsRequest request) {
        MasjidSettings settings = getSettingsEntity();

        MasjidSettings.Payment payment = settings.getPayment();
        if (payment == null) {
            payment = new MasjidSettings.Payment();
        }

        payment.setBankAccountName(request.getBankAccountName());
        payment.setBankName(request.getBankName());
        payment.setBankAccountNumber(request.getBankAccountNumber());
        payment.setBankSortCode(request.getBankSortCode());

        settings.setPayment(payment);

        MasjidSettings saved = settingsRepository.save(settings);
        log.info("Updated payment settings: id={}", saved.getId());
        return MasjidSettingsResponse.fromEntity(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public MemberMasjidInfoResponse getMasjidInfo() {
        MasjidSettings settings = getSettingsEntity();
        log.info("Retrieved masjid info for member API: id={}", settings.getId());
        MemberMasjidInfoResponse info = MemberMasjidInfoResponse.fromEntity(settings);
        if (info.isDonationsEnabled() && settings.isWebsiteEnabled() && settings.isWebsiteShowDonate()) {
            masjidRepository.findById(TenantContext.requireMasjidId())
                    .ifPresent(masjid -> info.setDonateUrl(websiteUrl(masjid.getSlug()) + "/donate"));
        }
        return info;
    }

    /** The masjid's website: {@code https://{slug}.{websiteDomain}}, or the local override. */
    private String websiteUrl(String slug) {
        if (websiteUrlOverride != null && !websiteUrlOverride.isBlank()) {
            return websiteUrlOverride.replaceAll("/+$", "");
        }
        return "https://" + slug + "." + websiteDomain;
    }

    @Override
    public MasjidSettingsResponse updateLogo(MultipartFile file) {
        checkLogo(file);
        String url = s3Service.uploadMasjidLogo(file);
        MasjidSettings settings = getSettingsEntity();
        String previous = settings.getLogoUrl();
        settings.setLogoUrl(url);
        settings.setLogoKey(null);
        MasjidSettings saved = settingsRepository.save(settings);
        log.info("Updated masjid logo: id={}", saved.getId());
        if (previous != null && !previous.equals(url)) {
            try {
                s3Service.deleteEventImages(List.of(previous));
            } catch (RuntimeException ex) {
                log.warn("Old logo could not be removed; it stays in storage. url={}", previous, ex);
            }
        }
        MasjidSettingsResponse response = MasjidSettingsResponse.fromEntity(saved);
        response.setStripe(stripeAccountService.getStatus());
        return response;
    }

    static void checkLogo(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new MARequestException("Choose a PNG or JPEG image for the logo.");
        }
        String type = file.getContentType() == null ? "" : file.getContentType().toLowerCase(Locale.ROOT);
        if (!type.equals("image/png") && !type.equals("image/jpeg")) {
            throw new MARequestException("The logo must be a PNG or JPEG image.");
        }
        if (file.getSize() > MAX_LOGO_BYTES) {
            throw new MARequestException("The logo must be smaller than 5 MB.");
        }
        BufferedImage image;
        try (InputStream in = file.getInputStream()) {
            image = ImageIO.read(in);
        } catch (IOException ex) {
            image = null;
        }
        if (image == null) {
            throw new MARequestException("That file couldn't be read as an image. Try saving it again as a PNG.");
        }
        if (image.getWidth() != image.getHeight()) {
            throw new MARequestException("The logo must be square. This one is " + image.getWidth() + " × " + image.getHeight() + ".");
        }
        if (image.getWidth() < MIN_LOGO_SIZE) {
            throw new MARequestException("The logo must be at least 1024 × 1024. This one is " + image.getWidth() + " × " + image.getHeight() + ".");
        }
    }

    /** Trims, drops blanks and repeats (ignoring case), and enforces the limits. */
    static List<String> cleanOther(List<String> other, String what) {
        if (other == null) return new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String item : other) {
            if (item == null || item.isBlank()) continue;
            String name = item.trim();
            if (name.length() > MAX_OTHER_LENGTH) {
                throw new MARequestException("Keep each of your own " + what + " under " + MAX_OTHER_LENGTH + " characters.");
            }
            if (seen.add(name.toLowerCase(Locale.ROOT))) out.add(name);
        }
        if (out.size() > MAX_OTHER) {
            throw new MARequestException("You can add up to " + MAX_OTHER + " of your own " + what + ".");
        }
        return out;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    @Override
    @Transactional(readOnly = true)
    public com.masjidapp.dto.settings.DonationOptions getDonationOptions() {
        return withFee(optionsOf(getSettingsEntity()));
    }

    @Override
    @Transactional
    public com.masjidapp.dto.settings.DonationOptions updateDonationOptions(com.masjidapp.dto.settings.DonationOptions options) {
        MasjidSettings settings = getSettingsEntity();
        if (options.getCoverFee() != null) settings.setDonationsCoverFee(options.getCoverFee());
        if (options.getAnonymous() != null) settings.setDonationsAnonymous(options.getAnonymous());
        if (options.getRecentDonors() != null) settings.setDonationsRecentDonors(options.getRecentDonors());
        MasjidSettings saved = settingsRepository.save(settings);
        log.info("Updated donation options: coverFee={}, anonymous={}, recentDonors={}",
                saved.isDonationsCoverFee(), saved.isDonationsAnonymous(), saved.isDonationsRecentDonors());
        return withFee(optionsOf(saved));
    }

    /** The card fee checkout charges (StripeConfig), so Donations & bank shows the same rate (MG-218, B7). */
    private com.masjidapp.dto.settings.DonationOptions withFee(com.masjidapp.dto.settings.DonationOptions options) {
        options.setFeePercent(stripeConfig.getFeePercent());
        options.setFeeFixed(stripeConfig.getFeeFixed());
        return options;
    }

    private static com.masjidapp.dto.settings.DonationOptions optionsOf(MasjidSettings s) {
        return com.masjidapp.dto.settings.DonationOptions.builder()
                .coverFee(s.isDonationsCoverFee())
                .anonymous(s.isDonationsAnonymous())
                .recentDonors(s.isDonationsRecentDonors())
                .build();
    }
}

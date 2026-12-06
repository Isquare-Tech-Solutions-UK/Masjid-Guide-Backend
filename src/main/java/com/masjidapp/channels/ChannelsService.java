package com.masjidapp.channels;

import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.push.DeviceRepository;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tv.TvDisplayService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChannelsService {

    /** The brand colours on offer: emerald, blue, gold and slate. */
    static final Set<String> BRAND_COLOURS = Set.of("#077734", "#1d4ed8", "#8f6806", "#36394a");
    static final String APP_STORE = "https://apps.apple.com/";
    static final String PLAY_STORE = "https://play.google.com/";
    /** The website looks on offer (Admin "Change the look"; the website draws the same ten). */
    static final Set<String> WEBSITE_LOOKS = Set.of("classic", "modern", "simple", "heritage", "andalus",
            "midnight", "sand", "ocean", "bloom", "mono");

    private final SettingsRepository settingsRepository;
    private final MasjidRepository masjidRepository;
    private final DeviceRepository deviceRepository;
    private final TvDisplayService tvDisplayService;

    @Value("${app.links.public-api-url:https://api.masjidguide.com/api/v1}")
    private String publicApiUrl;

    @Value("${app.links.website-domain:masjidguide.com}")
    private String websiteDomain;

    @Transactional(readOnly = true)
    public ChannelsOverview overview() {
        MasjidSettings s = settings();
        Masjid masjid = masjid();
        String appName = appNameOf(s);
        String link = shareLink(masjid);
        List<ChannelsOverview.Screen> screens = tvDisplayService.screens();
        return new ChannelsOverview(
                new ChannelsOverview.App(appName, s.getBrandColour(), s.getAppStatus(), deviceRepository.count(),
                        s.getAppStoreUrl(), s.getPlayStoreUrl(),
                        s.getShareMessage() != null ? s.getShareMessage() : defaultMessage(appName, link), link),
                new ChannelsOverview.Website(s.isWebsiteEnabled(), masjid.getSlug() + "." + websiteDomain,
                        s.getWebsiteLook(), WebsiteSections.of(s), s.getWebsitePublishedAt(), s.getWebsitePublishedBy()),
                new ChannelsOverview.Tv(s.getTvTheme(), screens));
    }

    @Transactional
    public ChannelsOverview updateApp(AppSettingsRequest request) {
        String colour = request.brandColour().toLowerCase();
        if (!BRAND_COLOURS.contains(colour)) {
            throw MARequestException.forField("brandColour", "Pick one of the colours");
        }
        MasjidSettings s = settings();
        s.setAppName(request.appName().trim());
        s.setBrandColour(colour);
        settingsRepository.save(s);
        log.info("App settings updated: name={}, colour={}", s.getAppName(), colour);
        return overview();
    }

    @Transactional
    public ChannelsOverview updateShare(ShareSettingsRequest request) {
        String apple = blankToNull(request.appStoreUrl());
        String google = blankToNull(request.playStoreUrl());
        if (apple != null && !apple.startsWith(APP_STORE)) {
            throw MARequestException.forField("appStoreUrl", "This doesn’t look like an App Store link. It starts with " + APP_STORE);
        }
        if (google != null && !google.startsWith(PLAY_STORE)) {
            throw MARequestException.forField("playStoreUrl", "This doesn’t look like a Google Play link. It starts with " + PLAY_STORE);
        }
        MasjidSettings s = settings();
        s.setAppStoreUrl(apple);
        s.setPlayStoreUrl(google);
        s.setShareMessage(blankToNull(request.shareMessage()));
        settingsRepository.save(s);
        log.info("Share details updated: appStore={}, play={}", apple != null, google != null);
        return overview();
    }

    @Transactional
    public ChannelsOverview updateWebsite(WebsiteSettingsRequest request) {
        MasjidSettings s = settings();
        if (request.look() != null) {
            String look = request.look().trim().toLowerCase();
            if (!WEBSITE_LOOKS.contains(look)) {
                throw MARequestException.forField("look", "Pick one of the looks");
            }
            s.setWebsiteLook(look);
        }
        if (request.sections() != null) {
            request.sections().applyTo(s);
        }
        settingsRepository.save(s);
        log.info("Website settings updated: look={}", s.getWebsiteLook());
        return overview();
    }

    /** Switches the website on or off; switching on records who did it and when. */
    @Transactional
    public ChannelsOverview switchWebsite(boolean on, String by) {
        MasjidSettings s = settings();
        if (on && !s.isWebsiteEnabled()) {
            s.setWebsitePublishedAt(Instant.now());
            s.setWebsitePublishedBy(by);
        }
        s.setWebsiteEnabled(on);
        settingsRepository.save(s);
        log.info("Website switched {} by {}", on ? "on" : "off", by);
        return overview();
    }

    @Transactional(readOnly = true)
    public MemberWebsite memberWebsite() {
        MasjidSettings s = settings();
        Masjid masjid = masjid();
        return new MemberWebsite(s.isWebsiteEnabled(), s.getName(), masjid.getSlug() + "." + websiteDomain,
                s.getWebsiteLook(), s.getBrandColour(), WebsiteSections.of(s), s.getAppStoreUrl(), s.getPlayStoreUrl());
    }

    static String defaultMessage(String appName, String link) {
        return "Assalamu alaikum! " + appName + " now has its own app — prayer times, Jama’ah reminders, events "
                + "and donations in one place. Download it here: " + link;
    }

    static String appNameOf(MasjidSettings s) {
        return s.getAppName() != null && !s.getAppName().isBlank() ? s.getAppName() : s.getName();
    }

    private String shareLink(Masjid masjid) {
        String base = publicApiUrl.endsWith("/") ? publicApiUrl.substring(0, publicApiUrl.length() - 1) : publicApiUrl;
        return base + "/links/app/" + masjid.getSlug();
    }

    private MasjidSettings settings() {
        return settingsRepository.findByMasjidId(TenantContext.requireMasjidId())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid settings not found"));
    }

    private Masjid masjid() {
        return masjidRepository.findById(TenantContext.requireMasjidId())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
    }

    private static String blankToNull(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }
}

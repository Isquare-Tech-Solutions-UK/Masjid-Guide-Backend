package com.masjidapp.channels;

import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.push.DeviceRepository;
import com.masjidapp.push.PushTopic;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tv.TvDisplayService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@RequiredArgsConstructor
@Slf4j
public class ChannelsService {

    /** The brand colours on offer: green (default), teal, navy, maroon and bronze. */
    static final Set<String> BRAND_COLOURS = Set.of("#077734", "#0f6e6e", "#1e3a6e", "#7a1f2b", "#8a6418");
    /** Colours offered before MG-212 (blue, gold, slate): a masjid that already has one can keep it. */
    static final Set<String> EARLIER_BRAND_COLOURS = Set.of("#1d4ed8", "#8f6806", "#36394a");
    /** The plans a masjid can be on. */
    static final Set<String> PLANS = Set.of("free", "starter", "pro");
    static final String APP_STORE = "https://apps.apple.com/";
    static final String PLAY_STORE = "https://play.google.com/";
    /** The website looks on offer (Admin "Change the look"; the website draws the same ten). */
    static final Set<String> WEBSITE_LOOKS = Set.of("classic", "modern", "simple", "heritage", "andalus",
            "midnight", "sand", "ocean", "bloom", "mono");
    /** The {@code type} of the silent push that tells the apps their settings changed. */
    static final String APP_SETTINGS_PUSH = "app_settings";

    private final FcmService fcmService;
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
        ChannelsOverview.Products products = new ChannelsOverview.Products(masjid.isProductApp(),
                masjid.isProductPages() || s.isWebsiteEnabled(), masjid.isProductScreens() || !screens.isEmpty());
        return new ChannelsOverview(planOf(masjid), products,
                new ChannelsOverview.App(appName, s.getBrandColour(), s.getAppStatus(), deviceRepository.count(),
                        s.getAppStoreUrl(), s.getPlayStoreUrl(),
                        s.getShareMessage() != null ? s.getShareMessage() : defaultMessage(appName, link), link),
                new ChannelsOverview.Website(s.isWebsiteEnabled(), masjid.getSlug() + "." + websiteDomain,
                        s.getWebsiteLook(), WebsiteSections.of(s), s.getWebsitePublishedAt(), s.getWebsitePublishedBy()),
                new ChannelsOverview.Tv(s.getTvTheme(), screens),
                com.masjidapp.onboarding.SetupSteps.wizard(products.app(), products.pages(), products.screens()));
    }

    /** The masjid's plan, lower case; anything unknown counts as free. */
    static String planOf(Masjid masjid) {
        String plan = masjid.getPlan() == null ? "" : masjid.getPlan().trim().toLowerCase();
        return PLANS.contains(plan) ? plan : "free";
    }

    @Transactional
    public ChannelsOverview updateApp(AppSettingsRequest request) {
        String colour = request.brandColour().toLowerCase();
        MasjidSettings s = settings();
        boolean keepsEarlier = EARLIER_BRAND_COLOURS.contains(colour) && colour.equals(s.getBrandColour());
        if (!BRAND_COLOURS.contains(colour) && !keepsEarlier) {
            throw MARequestException.forField("brandColour", "Pick one of the colours");
        }
        boolean colourChanged = !colour.equals(s.getBrandColour());
        s.setAppName(request.appName().trim());
        s.setBrandColour(colour);
        settingsRepository.save(s);
        log.info("App settings updated: name={}, colour={}", s.getAppName(), colour);
        if (colourChanged) {
            tellAppsAfterCommit(PushTopic.PRAYER_UPDATES.forCurrentMasjid(), colour);
        }
        return overview();
    }

    /**
     * Sends the new brand colour to the masjid's phones once the save has committed, as a
     * silent push on the prayer-updates topic (every install is always subscribed to it).
     * An open app recolours straight away; one in the background reads it when it next
     * comes to the front. A failed send is only logged by {@link FcmService}.
     */
    private void tellAppsAfterCommit(String topic, String colour) {
        Map<String, String> data = Map.of("type", APP_SETTINGS_PUSH, "silent", "true", "brandColour", colour);
        Runnable send = () -> fcmService.sendDataToTopic(topic, data);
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
        Masjid masjid = masjid();
        if (on && !masjid.isProductPages()) {
            masjid.setProductPages(true); // in use, so the console shows it too (MG-218, B5)
        }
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

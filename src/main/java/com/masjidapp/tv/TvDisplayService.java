package com.masjidapp.tv;

import com.masjidapp.contentchange.ContentChanges;
import com.masjidapp.channels.ChannelsOverview;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.push.PushTopic;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Masjid TV settings (Admin 09.16–09.23): what the screens show, their colour
 * theme, the connected screens, and the emergency message. Screens read the
 * same settings through their check-in ({@link #display}).
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TvDisplayService {

    public static final Set<String> THEMES = Set.of("emerald", "midnight", "maroon", "teal", "daylight");
    /** Screen layouts: Classic (clock, info panel, prayer table) or Big times (large prayer tiles). */
    public static final Set<String> LAYOUTS = Set.of("classic", "big");
    public static final String DEFAULT_LAYOUT = "classic";
    /** How long an emergency message can stay up; null means until an admin stops it. */
    public static final Set<Integer> EMERGENCY_MINUTES = Set.of(15, 30, 60, 120, 240);

    private final SettingsRepository settingsRepository;
    private final TvScreenRepository screenRepository;
    private final FcmService fcmService;
    private final ContentChanges contentChanges;
    private final Clock clock;

    public record Display(boolean showAnnouncements, boolean showEvents, boolean showCampaign, Boolean nightMode) {
    }

    public record Emergency(String message, Instant startedAt, Instant until, String startedBy) {
    }

    public record Overview(String theme, Display display, List<ChannelsOverview.Screen> screens, Emergency emergency) {
    }

    /**
     * What a screen shows, sent back on every check-in so changes reach it within one check-in.
     * {@code contentVersion} goes up whenever anything the screen shows is saved (prayer times,
     * logo and details, announcements, events, appeals); the screen reloads them when it changes.
     */
    public record ScreenDisplay(String name, String masjidName, String layout, String theme, Display display,
                                Emergency emergency, long contentVersion) {
    }

    @Transactional(readOnly = true)
    public Overview overview() {
        MasjidSettings s = settings();
        return new Overview(s.getTvTheme(), displayOf(s), screens(), emergencyOf(s));
    }

    @Transactional(readOnly = true)
    public List<ChannelsOverview.Screen> screens() {
        LocalDateTime onlineSince = LocalDateTime.now(clock).minus(TvScreen.ONLINE_WINDOW);
        return screenRepository.findAllByOrderByPairedAtAsc().stream()
                .map(t -> new ChannelsOverview.Screen(t.getId(), t.getName(), layoutOf(t), t.getPairedAt(), t.getLastSeenAt(),
                        t.getLastSeenAt() != null && t.getLastSeenAt().isAfter(onlineSince)))
                .toList();
    }

    @Transactional
    public Overview updateDisplay(Display display) {
        MasjidSettings s = settings();
        s.setTvShowAnnouncements(display.showAnnouncements());
        s.setTvShowEvents(display.showEvents());
        s.setTvShowCampaign(display.showCampaign());
        // Older dashboards omit nightMode when updating the other switches.
        if (display.nightMode() != null) {
            s.setTvNightMode(display.nightMode());
        }
        settingsRepository.save(s);
        return overview();
    }

    @Transactional
    public Overview updateTheme(String theme) {
        String t = theme == null ? "" : theme.trim().toLowerCase();
        if (!THEMES.contains(t)) {
            throw MARequestException.forField("theme", "Pick one of the colour themes");
        }
        MasjidSettings s = settings();
        s.setTvTheme(t);
        settingsRepository.save(s);
        log.info("TV theme changed to {}", t);
        return overview();
    }

    @Transactional
    public Overview updateScreen(UUID id, String name, String layout) {
        update(screen(id), name, layout);
        return overview();
    }

    /** From the TV's own menu (05.01): the name and layout sync back to the admin. */
    @Transactional
    public ScreenDisplay updateScreen(TvScreen screen, String name, String layout) {
        return display(update(screen, name, layout));
    }

    private TvScreen update(TvScreen screen, String name, String layout) {
        if (name != null) {
            if (name.isBlank()) throw MARequestException.forField("name", "Give the screen a name");
            screen.setName(name.trim());
        }
        if (layout != null) {
            String l = layout.trim().toLowerCase();
            if (!LAYOUTS.contains(l)) throw MARequestException.forField("layout", "Pick Classic or Big times");
            screen.setLayout(l);
        }
        return screenRepository.save(screen);
    }

    /** The TV's next check-in gets a 404 and it shows a pairing code again. */
    @Transactional
    public Overview removeScreen(UUID id) {
        screenRepository.delete(screen(id));
        log.info("TV screen removed: {}", id);
        return overview();
    }

    @Transactional
    public Overview startEmergency(String message, Integer minutes, boolean notifyApp, String startedBy) {
        if (minutes != null && !EMERGENCY_MINUTES.contains(minutes)) {
            throw MARequestException.forField("minutes", "Pick how long to show it");
        }
        MasjidSettings s = settings();
        Instant now = clock.instant();
        s.setEmergencyMessage(message.trim());
        s.setEmergencyStartedAt(now);
        s.setEmergencyUntil(minutes == null ? null : now.plus(Duration.ofMinutes(minutes)));
        s.setEmergencyStartedBy(startedBy);
        settingsRepository.save(s);
        log.warn("Emergency message started by {} for {}", startedBy, minutes == null ? "until stopped" : minutes + " min");
        if (notifyApp) {
            fcmService.sendToTopic(PushTopic.ANNOUNCEMENTS.forCurrentMasjid(), s.getName(), s.getEmergencyMessage(),
                    Map.of("type", "emergency"));
        }
        return overview();
    }

    @Transactional
    public Overview stopEmergency() {
        MasjidSettings s = settings();
        s.setEmergencyMessage(null);
        s.setEmergencyStartedAt(null);
        s.setEmergencyUntil(null);
        s.setEmergencyStartedBy(null);
        settingsRepository.save(s);
        log.info("Emergency message stopped");
        return overview();
    }

    /** For a screen's check-in: the current masjid's settings. */
    @Transactional(readOnly = true)
    public ScreenDisplay display(TvScreen screen) {
        MasjidSettings s = settings();
        return new ScreenDisplay(screen.getName(), s.getName(), layoutOf(screen), s.getTvTheme(), displayOf(s),
                emergencyOf(s), contentChanges.version(s.getMasjidId()));
    }

    private static String layoutOf(TvScreen screen) {
        return screen.getLayout() == null ? DEFAULT_LAYOUT : screen.getLayout();
    }

    private Display displayOf(MasjidSettings s) {
        return new Display(s.isTvShowAnnouncements(), s.isTvShowEvents(), s.isTvShowCampaign(), s.isTvNightMode());
    }

    /** The emergency message while it's up; null once stopped or past its end. */
    private Emergency emergencyOf(MasjidSettings s) {
        if (s.getEmergencyMessage() == null) return null;
        if (s.getEmergencyUntil() != null && !s.getEmergencyUntil().isAfter(clock.instant())) return null;
        return new Emergency(s.getEmergencyMessage(), s.getEmergencyStartedAt(), s.getEmergencyUntil(), s.getEmergencyStartedBy());
    }

    private TvScreen screen(UUID id) {
        return screenRepository.findById(id).orElseThrow(() -> new ResourceNotFoundException("That screen isn't connected any more."));
    }

    private MasjidSettings settings() {
        return settingsRepository.findByMasjidId(TenantContext.requireMasjidId())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid settings not found"));
    }
}

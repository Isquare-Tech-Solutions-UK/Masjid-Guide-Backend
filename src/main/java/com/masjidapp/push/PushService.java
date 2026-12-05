package com.masjidapp.push;

import com.masjidapp.entity.AnnouncementStatus;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.AnnouncementRepository;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** App installs of the current masjid: push tokens, topics and announcement opens. */
@Service
@RequiredArgsConstructor
public class PushService {

    private static final Pattern INSTALLATION_ID = Pattern.compile("[A-Za-z0-9_-]{8,64}");
    private static final Pattern PLATFORM = Pattern.compile("android|ios");

    private final DeviceRepository deviceRepository;
    private final AnnouncementReadRepository readRepository;
    private final AnnouncementRepository announcementRepository;

    public record Topics(String announcements, String events, String prayerUpdates) {
    }

    public record Registered(String installationId, Topics topics) {
    }

    /** The topics an app of the current masjid subscribes to. */
    public Topics topics() {
        return new Topics(PushTopic.ANNOUNCEMENTS.forCurrentMasjid(), PushTopic.EVENTS.forCurrentMasjid(),
                PushTopic.PRAYER_UPDATES.forCurrentMasjid());
    }

    /** Adds the install or updates its token; answers with the topics to subscribe to. */
    @Transactional
    public Registered register(String installationId, String fcmToken, String platform, String appVersion) {
        requireInstallationId(installationId);
        if (fcmToken == null || fcmToken.isBlank() || fcmToken.length() > 4096) {
            throw new IllegalArgumentException("fcmToken is required");
        }
        String normalisedPlatform = platform == null ? "" : platform.trim().toLowerCase();
        if (!PLATFORM.matcher(normalisedPlatform).matches()) {
            throw new IllegalArgumentException("platform must be android or ios");
        }
        Device device = deviceRepository.findByInstallationId(installationId)
                .orElseGet(() -> Device.builder().installationId(installationId).build());
        device.setFcmToken(fcmToken);
        device.setPlatform(normalisedPlatform);
        device.setAppVersion(appVersion == null || appVersion.length() > 32 ? null : appVersion);
        device.setLastSeenAt(LocalDateTime.now());
        deviceRepository.save(device);
        return new Registered(installationId, topics());
    }

    /** Forgets the install (signed out of notifications or uninstalled). */
    @Transactional
    public void unregister(String installationId) {
        requireInstallationId(installationId);
        deviceRepository.findByInstallationId(installationId).ifPresent(deviceRepository::delete);
    }

    /** Records that the install opened a sent announcement of the current masjid. */
    @Transactional
    public void recordOpen(UUID announcementId, String installationId) {
        requireInstallationId(installationId);
        announcementRepository.findById(announcementId)
                .filter(a -> a.getStatus() == AnnouncementStatus.sent)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found with id: " + announcementId));
        readRepository.recordOpen(TenantContext.requireMasjidId(), announcementId, installationId);
    }

    /** How many installs opened each announcement; missing ids were opened by none. */
    @Transactional(readOnly = true)
    public Map<UUID, Long> readCounts(Collection<UUID> announcementIds) {
        Map<UUID, Long> counts = new HashMap<>();
        if (announcementIds.isEmpty()) {
            return counts;
        }
        for (Object[] row : readRepository.countByAnnouncement(announcementIds)) {
            counts.put((UUID) row[0], ((Number) row[1]).longValue());
        }
        return counts;
    }

    private static void requireInstallationId(String installationId) {
        if (installationId == null || !INSTALLATION_ID.matcher(installationId).matches()) {
            throw new IllegalArgumentException("Installation id must be 8 to 64 letters, digits, - or _");
        }
    }
}

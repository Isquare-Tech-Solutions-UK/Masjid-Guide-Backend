package com.masjidapp.tenant;

import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.service.AnnouncementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Sends scheduled announcements when their time comes. 1.0 had no such job,
 * so an announcement saved as "scheduled" was never sent.
 * <p>
 * Runs every minute: lists active masjids as root, then works inside each
 * masjid in turn, using that masjid's own time zone for "now". One masjid
 * failing does not stop the others.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ScheduledAnnouncementJob {

    private final MasjidRepository masjidRepository;
    private final AnnouncementService announcementService;
    private final Clock clock;

    @Scheduled(cron = "${app.scheduler.announcements-cron:0 * * * * *}")
    public void run() {
        List<Masjid> masjids = TenantContext.runAsRoot(() -> masjidRepository.findByStatus(Masjid.STATUS_ACTIVE));
        for (Masjid masjid : masjids) {
            try {
                LocalDateTime now = LocalDateTime.now(clock.withZone(CurrentMasjid.zoneOf(masjid)));
                int sent = TenantContext.runAs(masjid.getId(),
                        () -> announcementService.sendDueScheduledAnnouncements(now));
                if (sent > 0) {
                    log.info("Sent {} scheduled announcement(s) for masjid {}", sent, masjid.getSlug());
                }
            } catch (RuntimeException ex) {
                log.error("Scheduled announcements failed for masjid {}: {}", masjid.getSlug(), ex.getMessage(), ex);
            }
        }
    }
}

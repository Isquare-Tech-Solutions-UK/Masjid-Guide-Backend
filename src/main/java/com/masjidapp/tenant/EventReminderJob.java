package com.masjidapp.tenant;

import com.masjidapp.entity.Masjid;
import com.masjidapp.events.EventReminderService;
import com.masjidapp.repository.MasjidRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Every five minutes, for each active masjid in its own time zone, sends the
 * 12-hour reminders that have come due.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventReminderJob {

    private final MasjidRepository masjidRepository;
    private final EventReminderService reminderService;
    private final Clock clock;

    @Scheduled(cron = "${app.scheduler.event-reminders-cron:0 */5 * * * *}")
    public void run() {
        List<Masjid> masjids = TenantContext.runAsRoot(() -> masjidRepository.findByStatus(Masjid.STATUS_ACTIVE));
        for (Masjid masjid : masjids) {
            try {
                LocalDateTime now = LocalDateTime.now(clock.withZone(CurrentMasjid.zoneOf(masjid)));
                int sent = TenantContext.runAs(masjid.getId(), () -> reminderService.sendDue(now));
                if (sent > 0) {
                    log.info("Sent {} event reminder(s) for masjid {}", sent, masjid.getSlug());
                }
            } catch (RuntimeException ex) {
                log.error("Event reminders failed for masjid {}: {}", masjid.getSlug(), ex.getMessage(), ex);
            }
        }
    }
}

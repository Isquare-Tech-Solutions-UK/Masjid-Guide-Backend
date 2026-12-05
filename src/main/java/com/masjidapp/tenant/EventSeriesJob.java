package com.masjidapp.tenant;

import com.masjidapp.entity.Masjid;
import com.masjidapp.events.EventSeriesService;
import com.masjidapp.repository.MasjidRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * Keeps repeating events about six months ahead: once a day, for each active
 * masjid, makes the occurrences that have come within range.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class EventSeriesJob {

    private final MasjidRepository masjidRepository;
    private final EventSeriesService eventSeriesService;
    private final Clock clock;

    @Scheduled(cron = "${app.scheduler.event-series-cron:0 30 1 * * *}")
    public void run() {
        List<Masjid> masjids = TenantContext.runAsRoot(() -> masjidRepository.findByStatus(Masjid.STATUS_ACTIVE));
        for (Masjid masjid : masjids) {
            try {
                LocalDate today = LocalDate.now(clock.withZone(CurrentMasjid.zoneOf(masjid)));
                int made = TenantContext.runAs(masjid.getId(), () -> eventSeriesService.extendAll(today));
                if (made > 0) {
                    log.info("Made {} event occurrence(s) for masjid {}", made, masjid.getSlug());
                }
            } catch (RuntimeException ex) {
                log.error("Event series job failed for masjid {}: {}", masjid.getSlug(), ex.getMessage(), ex);
            }
        }
    }
}

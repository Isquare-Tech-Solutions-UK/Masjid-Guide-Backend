package com.masjidapp.tenant;

import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.MasjidRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;

/**
 * Every hour, for each active masjid in its own time zone, completes the live
 * campaigns whose end date has passed, so admin, the app, the website and the
 * TV all treat them as finished.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CampaignEndJob {

    private final MasjidRepository masjidRepository;
    private final CampaignEndService campaignEndService;
    private final Clock clock;

    @Scheduled(cron = "${app.scheduler.campaign-end-cron:0 5 * * * *}")
    public void run() {
        List<Masjid> masjids = TenantContext.runAsRoot(() -> masjidRepository.findByStatus(Masjid.STATUS_ACTIVE));
        for (Masjid masjid : masjids) {
            try {
                LocalDate today = LocalDate.now(clock.withZone(CurrentMasjid.zoneOf(masjid)));
                int ended = TenantContext.runAs(masjid.getId(), () -> campaignEndService.completeEnded(today));
                if (ended > 0) {
                    log.info("Completed {} ended campaign(s) for masjid {}", ended, masjid.getSlug());
                }
            } catch (RuntimeException ex) {
                log.error("Ending campaigns failed for masjid {}: {}", masjid.getSlug(), ex.getMessage(), ex);
            }
        }
    }
}

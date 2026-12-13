package com.masjidapp.tenant;

import com.masjidapp.adminnotifications.AdminNotificationService;
import com.masjidapp.email.BrandedEmail;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.MasjidRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Every morning, for each active masjid, looks for days with no prayer times (this month and
 * the week ahead). When it finds a gap it hasn't reported yet it adds a notification to the
 * admin's bell and emails the masjid's admins (MG-218, B9).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MissingPrayerTimesJob {

    private final MasjidRepository masjidRepository;
    private final AdminNotificationService notifications;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final AdminUserRepository adminUserRepository;
    private final EmailService emailService;
    private final Clock clock;

    @Value("${app.links.console-url:https://admin.masjidguide.com}")
    private String consoleUrl = "https://admin.masjidguide.com";

    @Scheduled(cron = "${app.scheduler.missing-prayer-times-cron:0 0 7 * * *}")
    public void run() {
        List<Masjid> masjids = TenantContext.runAsRoot(() -> masjidRepository.findByStatus(Masjid.STATUS_ACTIVE));
        for (Masjid masjid : masjids) {
            try {
                check(masjid);
            } catch (RuntimeException ex) {
                log.error("Missing prayer times check failed for masjid {}: {}", masjid.getSlug(), ex.getMessage(), ex);
            }
        }
    }

    /** Reports this masjid's gap, once per set of missing days. Returns true when it reported one. */
    public boolean check(Masjid masjid) {
        LocalDate today = LocalDate.now(clock.withZone(CurrentMasjid.zoneOf(masjid)));
        List<LocalDate> missing = TenantContext.runAs(masjid.getId(), () -> notifications.missingPrayerDays(today));
        if (missing.isEmpty()) {
            return false;
        }
        String title = AdminNotificationService.missingTitle(missing, today);
        String body = AdminNotificationService.missingBody(missing, today);
        UUID ref = UUID.nameUUIDFromBytes(("prayer-missing-" + masjid.getId() + "-" + missing).getBytes());
        boolean isNew = TenantContext.runAs(masjid.getId(), () -> notifications.recordOnceIfNew(
                AdminNotificationService.PRAYER_TIMES_MISSING, title, body, ref));
        if (!isNew) {
            return false;
        }
        List<UUID> adminIds = TenantContext.runAsRoot(() -> membershipRepository.findByMasjidIdOrderByCreatedAtAsc(masjid.getId())
                .stream().map(m -> m.getAdminUserId()).toList());
        for (AdminUser admin : TenantContext.runAsRoot(() -> adminUserRepository.findAllById(adminIds))) {
            if (admin.isActive() && admin.getEmail() != null) {
                emailService.send(admin.getEmail(), title + " · " + masjid.getName(),
                        "Assalamu alaikum " + admin.getFullName() + ",\n\n" + body + "\n\nMasjid Guide",
                        BrandedEmail.prayerTimesMissing(admin.getFullName(), masjid.getName(), title, body, consoleUrl));
            }
        }
        log.info("Reported missing prayer times for masjid {}: {}", masjid.getSlug(), missing);
        return true;
    }
}

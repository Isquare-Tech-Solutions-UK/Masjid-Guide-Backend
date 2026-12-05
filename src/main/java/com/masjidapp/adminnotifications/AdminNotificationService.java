package com.masjidapp.adminnotifications;

import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.PrayerTimeRepository;
import com.masjidapp.tenant.CurrentMasjid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * The admin console's notifications panel (Figma 11.01). Other services
 * {@link #record} what happened; the panel lists the last 30 days, newest
 * first, plus a live line when prayer times are missing for the coming week.
 * "Mark all as read" is per admin, per masjid.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminNotificationService {

    public static final String DONATION_FAILED = "donation_failed";
    public static final String CAMPAIGN_MILESTONE = "campaign_milestone";
    public static final String REMINDER_SENT = "reminder_sent";
    public static final String PRAYER_TIMES_MISSING = "prayer_times_missing";

    static final Duration KEPT_FOR = Duration.ofDays(30);
    /** How far ahead missing prayer times are flagged. */
    static final int PRAYER_LOOKAHEAD_DAYS = 7;
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.UK);

    private final AdminNotificationRepository repository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final PrayerTimeRepository prayerTimeRepository;
    private final CurrentMasjid currentMasjid;

    /**
     * Adds a notification for the current masjid. Never fails its caller: a
     * notification is a courtesy, the donation or reminder already happened.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String kind, String title, String body, UUID refId) {
        try {
            repository.save(AdminNotification.builder()
                    .kind(kind).title(title).body(body).refId(refId).createdAt(LocalDateTime.now()).build());
        } catch (RuntimeException e) {
            log.warn("Could not record admin notification kind={} ref={}: {}", kind, refId, e.getMessage());
        }
    }

    /** Like {@link #record}, but only once per kind, subject and title (e.g. one "Halfway there" per campaign). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordOnce(String kind, String title, String body, UUID refId) {
        if (!repository.existsByKindAndRefIdAndTitle(kind, refId, title)) {
            record(kind, title, body, refId);
        }
    }

    @Transactional(readOnly = true)
    public AdminNotificationsView list(AdminUser me) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime readAt = membership(me).getNotificationsReadAt();
        List<AdminNotificationsView.Item> items = new ArrayList<>();
        AdminNotificationsView.Item missing = missingPrayerTimes(now);
        if (missing != null) {
            items.add(missing);
        }
        for (AdminNotification n : repository.findTop100ByCreatedAtAfterOrderByCreatedAtDesc(now.minus(KEPT_FOR))) {
            boolean unread = readAt == null || n.getCreatedAt().isAfter(readAt);
            items.add(new AdminNotificationsView.Item(n.getId(), n.getKind(), n.getTitle(), n.getBody(), n.getRefId(),
                    n.getCreatedAt(), unread, null));
        }
        int unread = (int) items.stream().filter(AdminNotificationsView.Item::unread).count();
        return new AdminNotificationsView(items, unread);
    }

    /** Everything up to now is read for this admin; also clears notifications older than 30 days. */
    @Transactional
    public AdminNotificationsView markAllRead(AdminUser me) {
        AdminMasjidMembership m = membership(me);
        LocalDateTime now = LocalDateTime.now();
        m.setNotificationsReadAt(now);
        membershipRepository.save(m);
        repository.deleteOlderThan(now.minus(KEPT_FOR));
        return list(me);
    }

    /** A live line, not stored: it goes away by itself once the times are uploaded. Always unread. */
    private AdminNotificationsView.Item missingPrayerTimes(LocalDateTime now) {
        LocalDate today = LocalDate.now(currentMasjid.zone());
        LocalDate last = today.plusDays(PRAYER_LOOKAHEAD_DAYS - 1L);
        Set<LocalDate> have = new HashSet<>();
        prayerTimeRepository.findByDateBetweenOrderByDateAsc(today, last).forEach(p -> have.add(p.getDate()));
        LocalDate firstMissing = today.datesUntil(last.plusDays(1)).filter(d -> !have.contains(d)).findFirst().orElse(null);
        if (firstMissing == null) {
            return null;
        }
        String when = firstMissing.equals(today) ? "today" : firstMissing.equals(today.plusDays(1)) ? "tomorrow" : DAY.format(firstMissing);
        return new AdminNotificationsView.Item(
                UUID.nameUUIDFromBytes(("prayer-missing-" + firstMissing).getBytes()),
                PRAYER_TIMES_MISSING,
                "Prayer times missing from " + when,
                "The app, website and TV have no times to show from " + when + ". Upload the timetable to fill the gap.",
                null, now, true, "upload_prayer_times");
    }

    private AdminMasjidMembership membership(AdminUser me) {
        return membershipRepository.findByAdminUserIdAndMasjidId(me.getId(), currentMasjid.id()).orElseThrow();
    }
}

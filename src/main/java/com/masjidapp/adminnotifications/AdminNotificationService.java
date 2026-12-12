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
    private static final DateTimeFormatter SHORT_DAY = DateTimeFormatter.ofPattern("d MMM", Locale.UK);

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

    /** Like {@link #recordOnce}, and says whether it recorded one. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean recordOnceIfNew(String kind, String title, String body, UUID refId) {
        if (repository.existsByKindAndRefIdAndTitle(kind, refId, title)) {
            return false;
        }
        repository.save(AdminNotification.builder()
                .kind(kind).title(title).body(body).refId(refId).createdAt(LocalDateTime.now()).build());
        return true;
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
            if (PRAYER_TIMES_MISSING.equals(n.getKind())) {
                continue; // the daily check's record of what it emailed; the live line above says what's missing now
            }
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
        List<LocalDate> missing = missingPrayerDays(today);
        if (missing.isEmpty()) {
            return null;
        }
        return new AdminNotificationsView.Item(
                UUID.nameUUIDFromBytes(("prayer-missing-" + missing).getBytes()),
                PRAYER_TIMES_MISSING, missingTitle(missing, today), missingBody(missing, today),
                null, now, true, "upload_prayer_times");
    }

    /**
     * The days with no prayer times, from the 1st of this month (in the masjid's zone) to a week
     * ahead, so a gap earlier in the month (MG-218, B9: 1 Dec) is reported as well as one coming up.
     * Call with the masjid as the current tenant.
     */
    @Transactional(readOnly = true)
    public List<LocalDate> missingPrayerDays(LocalDate today) {
        LocalDate first = today.withDayOfMonth(1);
        LocalDate last = today.plusDays(PRAYER_LOOKAHEAD_DAYS - 1L);
        Set<LocalDate> have = new HashSet<>();
        prayerTimeRepository.findByDateBetweenOrderByDateAsc(first, last).forEach(p -> have.add(p.getDate()));
        return first.datesUntil(last.plusDays(1)).filter(d -> !have.contains(d)).toList();
    }

    /** "Prayer times missing for today", "… for Monday 1 December", "… for 3 days from Monday 1 December". */
    public static String missingTitle(List<LocalDate> missing, LocalDate today) {
        String first = dayName(missing.get(0), today);
        return missing.size() == 1
                ? "Prayer times missing for " + first
                : "Prayer times missing for " + missing.size() + " days from " + first;
    }

    public static String missingBody(List<LocalDate> missing, LocalDate today) {
        List<String> days = missing.stream().limit(6).map(d -> SHORT_DAY.format(d)).toList();
        String list = String.join(", ", days) + (missing.size() > days.size() ? " and " + (missing.size() - days.size()) + " more" : "");
        return "The app, website and TV have no times to show for " + list
                + ". Upload the timetable or add the times in Prayer times to fill the gap.";
    }

    private static String dayName(LocalDate d, LocalDate today) {
        return d.equals(today) ? "today" : d.equals(today.plusDays(1)) ? "tomorrow" : DAY.format(d);
    }

    private AdminMasjidMembership membership(AdminUser me) {
        return membershipRepository.findByAdminUserIdAndMasjidId(me.getId(), currentMasjid.id()).orElseThrow();
    }
}

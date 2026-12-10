package com.masjidapp.home;

import com.masjidapp.tenant.CurrentMasjid;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads the Home page numbers for the current masjid. Row-level security keeps
 * every query to that masjid. Days are the masjid's own calendar days.
 */
@Service
@RequiredArgsConstructor
public class HomeSummaryService {

    @PersistenceContext
    private EntityManager em;

    private final CurrentMasjid currentMasjid;
    private final Clock clock;

    @Transactional(readOnly = true)
    public HomeSummaryResponse summary() {
        ZoneId zone = currentMasjid.zone();
        LocalDate today = LocalDate.now(clock.withZone(zone));
        return new HomeSummaryResponse(today, donations(zone, today), events(zone), reach());
    }

    private HomeSummaryResponse.Donations donations(ZoneId zone, LocalDate today) {
        LocalDate from = today.minusDays(29);
        LocalDate lastMonthStart = today.withDayOfMonth(1).minusMonths(1);
        LocalDate earliest = lastMonthStart.isBefore(from) ? lastMonthStart : from;

        // Completed gifts per local day since the earliest day we need.
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                SELECT (COALESCE(completed_at, created_at) AT TIME ZONE 'UTC' AT TIME ZONE :tz)::date AS day,
                       SUM(amount), COUNT(*), SUM(CASE WHEN cover_fee THEN 1 ELSE 0 END)
                FROM donations
                WHERE status = 'completed'
                  AND COALESCE(completed_at, created_at) >= :since
                GROUP BY 1
                """)
                .setParameter("tz", zone.getId())
                .setParameter("since", utc(earliest.atStartOfDay(zone).toLocalDateTime(), zone))
                .getResultList();

        Map<LocalDate, BigDecimal> totals = new HashMap<>();
        long gifts = 0;
        long covered = 0;
        for (Object[] row : rows) {
            LocalDate day = ((Date) row[0]).toLocalDate();
            totals.put(day, (BigDecimal) row[1]);
            if (!day.isBefore(from)) {
                gifts += ((Number) row[2]).longValue();
                covered += ((Number) row[3]).longValue();
            }
        }

        List<HomeSummaryResponse.Day> days = new ArrayList<>(30);
        for (LocalDate d = from; !d.isAfter(today); d = d.plusDays(1)) {
            days.add(new HomeSummaryResponse.Day(d, totals.getOrDefault(d, BigDecimal.ZERO)));
        }
        BigDecimal thisMonth = sum(totals, today.withDayOfMonth(1), today);
        BigDecimal lastMonth = sum(totals, lastMonthStart, today.withDayOfMonth(1).minusDays(1));
        Double share = gifts == 0 ? null : (double) covered / gifts;
        return new HomeSummaryResponse.Donations(thisMonth, lastMonth, days, gifts, share);
    }

    private HomeSummaryResponse.Events events(ZoneId zone) {
        // Event dates are stored as the masjid's local wall-clock time. A
        // repeating event counts once, as it shows as one card in the lists.
        LocalDateTime now = LocalDateTime.now(clock.withZone(zone));
        Object[] row = (Object[]) em.createNativeQuery("""
                SELECT COUNT(DISTINCT COALESCE(series_id, id)),
                       COUNT(DISTINCT CASE WHEN date < :weekEnd THEN COALESCE(series_id, id) END)
                FROM events
                WHERE status = 'published' AND NOT is_deleted
                  AND COALESCE(end_date, date) >= :now
                """)
                .setParameter("now", now)
                .setParameter("weekEnd", now.plusDays(7))
                .getSingleResult();
        long upcoming = ((Number) row[0]).longValue();
        long week = row[1] == null ? 0 : ((Number) row[1]).longValue();
        return new HomeSummaryResponse.Events(upcoming, week);
    }

    private HomeSummaryResponse.AnnouncementReach reach() {
        long devices = ((Number) em.createNativeQuery("SELECT COUNT(*) FROM devices").getSingleResult()).longValue();
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        Double recent = reachBetween(now.minusDays(30), now, devices);
        Double before = reachBetween(now.minusDays(60), now.minusDays(30), devices);
        return new HomeSummaryResponse.AnnouncementReach(recent, before, devices);
    }

    /** Average share of installs that opened each announcement pushed in [from, to) within 24 hours. */
    private Double reachBetween(LocalDateTime from, LocalDateTime to, long devices) {
        if (devices == 0) {
            return null;
        }
        @SuppressWarnings("unchecked")
        List<Object[]> rows = em.createNativeQuery("""
                SELECT a.id, COUNT(r.id)
                FROM announcements a
                LEFT JOIN announcement_reads r
                       ON r.announcement_id = a.id
                      AND r.opened_at < a.notification_sent_at + interval '24 hours'
                WHERE a.notification_sent_at >= :from AND a.notification_sent_at < :to
                GROUP BY a.id
                """)
                .setParameter("from", from)
                .setParameter("to", to)
                .getResultList();
        if (rows.isEmpty()) {
            return null;
        }
        double total = 0;
        for (Object[] row : rows) {
            total += Math.min(1.0, ((Number) row[1]).doubleValue() / devices);
        }
        return total / rows.size();
    }

    private static BigDecimal sum(Map<LocalDate, BigDecimal> totals, LocalDate from, LocalDate to) {
        BigDecimal sum = BigDecimal.ZERO;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            sum = sum.add(totals.getOrDefault(d, BigDecimal.ZERO));
        }
        return sum;
    }

    /** Local wall-clock time in the masjid's zone to the UTC wall-clock time stored in the database. */
    private static LocalDateTime utc(LocalDateTime local, ZoneId zone) {
        return local.atZone(zone).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }
}

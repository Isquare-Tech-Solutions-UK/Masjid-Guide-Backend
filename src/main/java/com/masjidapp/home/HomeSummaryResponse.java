package com.masjidapp.home;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The numbers on the admin Home page (Figma 02.02): donations this month and
 * the last 30 days, upcoming events, and how many installs open an
 * announcement within a day.
 */
public record HomeSummaryResponse(
        LocalDate today,
        Donations donations,
        Events events,
        AnnouncementReach announcementReach) {

    /**
     * @param thisMonth       completed gifts since the 1st of this month
     * @param lastMonth       the whole of last month, for the comparison
     * @param last30Days      one entry per day, oldest first, ending today
     * @param giftsLast30Days number of completed gifts in those 30 days
     * @param coveredFeeShare share (0 to 1) of those gifts that covered the processing fee; null with no gifts
     */
    public record Donations(
            BigDecimal thisMonth,
            BigDecimal lastMonth,
            List<Day> last30Days,
            long giftsLast30Days,
            Double coveredFeeShare) {
    }

    public record Day(LocalDate date, BigDecimal total) {
    }

    /**
     * @param upcoming published events from now on
     * @param nextSevenDays those starting in the next 7 days
     */
    public record Events(long upcoming, long nextSevenDays) {
    }

    /**
     * @param last30Days     average share (0 to 1) of registered installs that opened an
     *                       announcement within 24 hours of its push, over announcements pushed in
     *                       the last 30 days; null when none were pushed or no installs are registered
     * @param previous30Days the same for the 30 days before, for the comparison; null likewise
     * @param devices        installs registered for push now
     */
    public record AnnouncementReach(Double last30Days, Double previous30Days, long devices) {
    }
}

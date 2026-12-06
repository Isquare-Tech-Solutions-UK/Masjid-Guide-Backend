package com.masjidapp.events;

import org.junit.jupiter.api.Test;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RecurrenceTest {

    private static final LocalDate FRI = LocalDate.of(2027, 1, 1); // a Friday

    private static EventSeries series(String repeat, Integer interval, String days, String monthlyBy, String until,
                                      Integer count, LocalDate start) {
        return new RepeatRequest(repeat, interval, days, monthlyBy, until, count).toSeries(start);
    }

    @Test
    void weeklyOnTheEventsDay() {
        EventSeries s = series("weekly", null, null, null, "2027-01-29", null, FRI);
        assertThat(Recurrence.dates(s, FRI, FRI.plusYears(1))).containsExactly(
                LocalDate.of(2027, 1, 8), LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 22), LocalDate.of(2027, 1, 29));
    }

    @Test
    void weeklyOnSeveralDaysEveryOtherWeekWithACount() {
        EventSeries s = series("weekly", 2, "fri,mon", null, null, 5, FRI);
        // The count includes the first event.
        assertThat(Recurrence.dates(s, null, FRI.plusYears(1))).containsExactly(
                FRI, LocalDate.of(2027, 1, 11), LocalDate.of(2027, 1, 15), LocalDate.of(2027, 1, 25), LocalDate.of(2027, 1, 29));
        assertThat(s.getDaysOfWeek()).isEqualTo("MON,FRI");
    }

    @Test
    void monthlyByDateSkipsMonthsWithoutIt() {
        EventSeries s = series("monthly", null, null, null, null, 4, LocalDate.of(2027, 1, 31));
        assertThat(Recurrence.dates(s, null, LocalDate.of(2028, 1, 1))).containsExactly(
                LocalDate.of(2027, 1, 31), LocalDate.of(2027, 3, 31), LocalDate.of(2027, 5, 31), LocalDate.of(2027, 7, 31));
    }

    @Test
    void monthlyByWeekdayKeepsTheNthWeekdayAndFifthMeansLast() {
        EventSeries first = series("monthly", null, null, "weekday", null, 3, FRI);
        assertThat(Recurrence.dates(first, null, LocalDate.of(2028, 1, 1))).containsExactly(
                FRI, LocalDate.of(2027, 2, 5), LocalDate.of(2027, 3, 5));
        EventSeries last = series("monthly", null, null, "weekday", null, 3, LocalDate.of(2027, 1, 29));
        assertThat(Recurrence.dates(last, null, LocalDate.of(2028, 1, 1))).containsExactly(
                LocalDate.of(2027, 1, 29), LocalDate.of(2027, 2, 26), LocalDate.of(2027, 3, 26));
    }

    @Test
    void dailyUpToTheHorizon() {
        EventSeries s = series("daily", 3, null, null, null, null, FRI);
        assertThat(Recurrence.dates(s, FRI, FRI.plusDays(10))).containsExactly(
                FRI.plusDays(3), FRI.plusDays(6), FRI.plusDays(9));
    }

    @Test
    void rejectsBadRules() {
        assertThatThrownBy(() -> series("yearly", null, null, null, null, null, FRI))
                .hasMessage("repeat must be none, daily, weekly or monthly");
        assertThatThrownBy(() -> series("weekly", null, "MON", null, null, null, FRI))
                .hasMessage("The event is on a Friday but repeats on Monday. Include Friday or move the first date.");
        assertThatThrownBy(() -> series("weekly", null, "FUNDAY", null, null, null, FRI))
                .hasMessageStartingWith("Unknown day \"FUNDAY\"");
        assertThatThrownBy(() -> series("daily", null, null, null, "2030-01-01", null, FRI))
                .hasMessage("repeatUntil can be at most 2 years after the event");
        assertThatThrownBy(() -> series("daily", null, null, null, null, 1, FRI))
                .hasMessage("repeatCount must be between 2 and 200");
        assertThat(new RepeatRequest("none", null, null, null, null, null).repeats()).isFalse();
    }
}

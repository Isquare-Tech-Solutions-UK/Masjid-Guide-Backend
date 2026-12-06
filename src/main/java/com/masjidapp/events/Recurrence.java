package com.masjidapp.events;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** The days a series falls on. Counting starts at starts_on, which is always the first occurrence. */
public final class Recurrence {

    private Recurrence() {
    }

    /**
     * Occurrence days after {@code after} (exclusive, null for none) up to {@code to}
     * (inclusive), within the series' end date and count.
     */
    public static List<LocalDate> dates(EventSeries series, LocalDate after, LocalDate to) {
        LocalDate last = series.getUntilDate() == null || series.getUntilDate().isAfter(to) ? to : series.getUntilDate();
        int max = series.getMaxCount() == null ? Integer.MAX_VALUE : series.getMaxCount();
        List<LocalDate> out = new ArrayList<>();
        int count = 0;
        for (LocalDate day : new Walker(series)) {
            if (day.isAfter(last) || count >= max) {
                break;
            }
            count++;
            if (after == null || day.isAfter(after)) {
                out.add(day);
            }
        }
        return out;
    }

    /** Endless, ascending walk of a series' days. */
    private record Walker(EventSeries series) implements Iterable<LocalDate> {
        @Override
        public java.util.Iterator<LocalDate> iterator() {
            return new java.util.Iterator<>() {
                private final LocalDate start = series.getStartsOn();
                private final int step = Math.max(1, series.getIntervalCount());
                private final List<LocalDate> buffer = new ArrayList<>();
                private long period = 0;

                @Override
                public boolean hasNext() {
                    return true;
                }

                @Override
                public LocalDate next() {
                    // Months without the day (the 31st) or weekday slot yield nothing,
                    // so cap the search instead of looping for ever.
                    int guard = 0;
                    while (buffer.isEmpty()) {
                        if (guard++ > 1000) {
                            throw new IllegalStateException("Series has no further dates");
                        }
                        buffer.addAll(period(period));
                        period += step;
                    }
                    return buffer.remove(0);
                }

                private List<LocalDate> period(long n) {
                    switch (series.getFrequency()) {
                        case DAILY:
                            return List.of(start.plusDays(n));
                        case WEEKLY: {
                            LocalDate monday = start.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(n);
                            Set<DayOfWeek> days = series.days();
                            List<LocalDate> week = new ArrayList<>();
                            for (DayOfWeek day : DayOfWeek.values()) {
                                LocalDate date = monday.plusDays(day.ordinal());
                                if (days.contains(day) && !date.isBefore(start)) {
                                    week.add(date);
                                }
                            }
                            return week;
                        }
                        case MONTHLY: {
                            YearMonth month = YearMonth.from(start).plusMonths(n);
                            if (series.getMonthlyBy() == EventSeries.MonthlyBy.WEEKDAY) {
                                int nth = (start.getDayOfMonth() - 1) / 7 + 1;
                                LocalDate date = nth >= 5
                                        ? month.atEndOfMonth().with(TemporalAdjusters.lastInMonth(start.getDayOfWeek()))
                                        : month.atDay(1).with(TemporalAdjusters.dayOfWeekInMonth(nth, start.getDayOfWeek()));
                                return List.of(date);
                            }
                            return month.isValidDay(start.getDayOfMonth())
                                    ? List.of(month.atDay(start.getDayOfMonth())) : List.of();
                        }
                        default:
                            throw new IllegalStateException();
                    }
                }
            };
        }
    }
}

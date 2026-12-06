package com.masjidapp.events;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * The repeat fields of an event form. {@code repeat} is none, daily, weekly or
 * monthly; the rest are optional.
 *
 * @param repeat     none (default), daily, weekly, monthly
 * @param interval   every N days, weeks or months (default 1, at most 12)
 * @param days       weekly only: MON,FRI (default the weekday of the event)
 * @param monthlyBy  monthly only: date (the 15th, default) or weekday (the first Friday)
 * @param until      last day (yyyy-MM-dd), at most two years after the event
 * @param count      number of occurrences including the first, 2 to 200
 */
public record RepeatRequest(String repeat, Integer interval, String days, String monthlyBy, String until,
                            Integer count) {

    public static final int MAX_YEARS = 2;
    public static final int MAX_COUNT = 200;

    public boolean repeats() {
        return repeat != null && !repeat.isBlank() && !repeat.equalsIgnoreCase("none");
    }

    /** A new series for an event starting on {@code start}; throws IllegalArgumentException (400) on a bad rule. */
    public EventSeries toSeries(LocalDate start) {
        EventSeries.Frequency frequency;
        try {
            frequency = EventSeries.Frequency.valueOf(repeat.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("repeat must be none, daily, weekly or monthly");
        }
        int every = interval == null ? 1 : interval;
        if (every < 1 || every > 12) {
            throw new IllegalArgumentException("repeatInterval must be between 1 and 12");
        }
        EventSeries series = EventSeries.builder()
                .frequency(frequency)
                .intervalCount(every)
                .startsOn(start)
                .generatedUntil(start)
                .build();

        if (frequency == EventSeries.Frequency.WEEKLY && days != null && !days.isBlank()) {
            series.setDaysOfWeek(days);
            Set<java.time.DayOfWeek> parsed = series.days();
            if (!parsed.contains(start.getDayOfWeek())) {
                throw new IllegalArgumentException("The event is on a " + name(start.getDayOfWeek())
                        + " but repeats on " + parsed.stream().map(RepeatRequest::name).collect(Collectors.joining(", "))
                        + ". Include " + name(start.getDayOfWeek()) + " or move the first date.");
            }
            series.setDaysOfWeek(parsed.stream().map(d -> d.name().substring(0, 3)).collect(Collectors.joining(",")));
        }
        if (frequency == EventSeries.Frequency.MONTHLY) {
            series.setMonthlyBy(monthlyBy != null && monthlyBy.trim().equalsIgnoreCase("weekday")
                    ? EventSeries.MonthlyBy.WEEKDAY : EventSeries.MonthlyBy.DAY_OF_MONTH);
        }

        if (until != null && !until.isBlank()) {
            LocalDate last;
            try {
                last = LocalDate.parse(until.trim());
            } catch (DateTimeParseException e) {
                throw new IllegalArgumentException("repeatUntil must be a date like 2027-06-30");
            }
            if (last.isBefore(start)) {
                throw new IllegalArgumentException("repeatUntil is before the event starts");
            }
            if (last.isAfter(start.plusYears(MAX_YEARS))) {
                throw new IllegalArgumentException("repeatUntil can be at most " + MAX_YEARS + " years after the event");
            }
            series.setUntilDate(last);
        }
        if (count != null) {
            if (count < 2 || count > MAX_COUNT) {
                throw new IllegalArgumentException("repeatCount must be between 2 and " + MAX_COUNT);
            }
            series.setMaxCount(count);
        }
        return series;
    }

    /** Monday, Tuesday … for messages. */
    private static String name(java.time.DayOfWeek day) {
        String n = day.name();
        return n.charAt(0) + n.substring(1).toLowerCase(Locale.ROOT);
    }
}

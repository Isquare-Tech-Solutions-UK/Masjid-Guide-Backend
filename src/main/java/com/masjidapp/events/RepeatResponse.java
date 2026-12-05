package com.masjidapp.events;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** How an event repeats, for showing "Every week on Friday until 30 Jun". */
public record RepeatResponse(UUID seriesId, String frequency, int interval, List<String> days, String monthlyBy,
                             LocalDate until, Integer count) {

    public static RepeatResponse of(EventSeries series) {
        if (series == null) {
            return null;
        }
        return new RepeatResponse(
                series.getId(),
                series.getFrequency().name().toLowerCase(),
                series.getIntervalCount(),
                series.getFrequency() == EventSeries.Frequency.WEEKLY
                        ? series.days().stream().map(d -> d.name().substring(0, 3)).toList() : null,
                series.getMonthlyBy() == null ? null
                        : series.getMonthlyBy() == EventSeries.MonthlyBy.WEEKDAY ? "weekday" : "date",
                series.getUntilDate(),
                series.getMaxCount());
    }
}

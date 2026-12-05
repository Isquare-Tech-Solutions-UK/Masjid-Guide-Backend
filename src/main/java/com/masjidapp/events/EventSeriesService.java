package com.masjidapp.events;

import com.masjidapp.entity.Event;
import com.masjidapp.repository.EventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Makes the occurrences of repeating events. Each occurrence is a copy of the
 * series' latest event on its own day, at the same time and length. Occurrences
 * are made about six months ahead; {@link #extendAll} makes more as time passes.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventSeriesService {

    public static final int HORIZON_DAYS = 183;

    private final EventSeriesRepository seriesRepository;
    private final EventRepository eventRepository;

    /** Starts a series with {@code first} as its first occurrence and makes the next ones. */
    @Transactional
    public EventSeries start(Event first, RepeatRequest repeat, LocalDate today) {
        EventSeries series = repeat.toSeries(first.getDate().toLocalDate());
        series = seriesRepository.save(series);
        first.setSeries(series);
        eventRepository.save(first);
        fill(series, first, horizon(today, series));
        return series;
    }

    /** Makes occurrences up to the horizon for every series that needs them. Returns how many were made. */
    @Transactional
    public int extendAll(LocalDate today) {
        int made = 0;
        LocalDate horizon = today.plusDays(HORIZON_DAYS);
        for (EventSeries series : seriesRepository.findNeedingOccurrences(horizon)) {
            Optional<Event> latest = eventRepository.findFirstBySeriesIdOrderByDateDesc(series.getId());
            if (latest.isEmpty()) {
                // Every occurrence was deleted: the series is over.
                series.setUntilDate(series.getGeneratedUntil());
                seriesRepository.save(series);
                continue;
            }
            made += fill(series, latest.get(), horizon(today, series));
        }
        return made;
    }

    /** Ends a series the day before {@code day}, so no more occurrences are made from it. */
    @Transactional
    public void endBefore(EventSeries series, LocalDate day) {
        LocalDate last = day.minusDays(1);
        if (series.getUntilDate() == null || series.getUntilDate().isAfter(last)) {
            series.setUntilDate(last.isBefore(series.getStartsOn()) ? series.getStartsOn() : last);
        }
        if (series.getGeneratedUntil().isAfter(series.getUntilDate())) {
            series.setGeneratedUntil(series.getUntilDate());
        }
        seriesRepository.save(series);
    }

    private int fill(EventSeries series, Event template, LocalDate horizon) {
        List<LocalDate> days = Recurrence.dates(series, series.getGeneratedUntil(), horizon);
        Duration length = template.getEndDate() == null ? null : Duration.between(template.getDate(), template.getEndDate());
        List<Event> copies = new ArrayList<>();
        for (LocalDate day : days) {
            Event copy = copyOf(template);
            copy.setDate(day.atTime(template.getDate().toLocalTime()));
            copy.setEndDate(length == null ? null : copy.getDate().plus(length));
            copies.add(copy);
        }
        eventRepository.saveAll(copies);
        series.setGeneratedUntil(horizon.isAfter(series.getGeneratedUntil()) ? horizon : series.getGeneratedUntil());
        if (series.getUntilDate() != null && series.getGeneratedUntil().isAfter(series.getUntilDate())) {
            series.setGeneratedUntil(series.getUntilDate());
        }
        seriesRepository.save(series);
        if (!copies.isEmpty()) {
            log.info("Made {} occurrence(s) of series {} up to {}", copies.size(), series.getId(), series.getGeneratedUntil());
        }
        return copies.size();
    }

    private static LocalDate horizon(LocalDate today, EventSeries series) {
        LocalDate from = today.isAfter(series.getStartsOn()) ? today : series.getStartsOn();
        return from.plusDays(HORIZON_DAYS);
    }

    private static Event copyOf(Event template) {
        return Event.builder()
                .title(template.getTitle())
                .speaker(template.getSpeaker())
                .link(template.getLink())
                .images(new ArrayList<>(template.getImages() == null ? List.of() : template.getImages()))
                .description(template.getDescription())
                .venue(template.getVenue())
                .eventType(template.getEventType())
                .status(template.getStatus())
                .publishedAt(template.getPublishedAt())
                .createdBy(template.getCreatedBy())
                .channels(template.getChannels() == null ? null
                        : com.masjidapp.entity.ChannelFlags.everywhere().with(template.getChannels().isApp(),
                                template.getChannels().isWebsite(), template.getChannels().isTv()))
                .series(template.getSeries())
                .build();
    }
}

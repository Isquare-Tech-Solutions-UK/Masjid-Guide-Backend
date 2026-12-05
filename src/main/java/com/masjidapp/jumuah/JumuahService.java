package com.masjidapp.jumuah;

import com.fasterxml.jackson.databind.JsonNode;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.PrayerTime;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.PrayerTimeRepository;
import com.masjidapp.tenant.CurrentMasjid;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Optional;

/**
 * Jumu'ah times: a Friday's own times from the timetable, else the masjid's
 * standing times.
 */
@Service
@RequiredArgsConstructor
public class JumuahService {

    private final CurrentMasjid currentMasjid;
    private final MasjidRepository masjidRepository;
    private final PrayerTimeRepository prayerTimeRepository;

    @Transactional(readOnly = true)
    public JsonNode standing() {
        return currentMasjid.get().getJumuahTimes();
    }

    /** Replaces the standing times; an empty list clears them. Returns them tidied. */
    @Transactional
    public JsonNode setStanding(JsonNode slots) {
        Masjid masjid = currentMasjid.get();
        masjid.setJumuahTimes(JumuahSlots.normalise(slots));
        masjidRepository.save(masjid);
        return masjid.getJumuahTimes();
    }

    /** The times for a Friday: its own if it has any, else the standing ones. Null for other days. */
    public JsonNode forDay(LocalDate date, JsonNode own, JsonNode standing) {
        if (date.getDayOfWeek() != DayOfWeek.FRIDAY) {
            return null;
        }
        return own != null && !own.isNull() && !own.isEmpty() ? own : standing;
    }

    /** This Friday (today when it is Friday) or the next, with its times. Null when there are none. */
    @Transactional(readOnly = true)
    public NextJumuah next(LocalDate today) {
        LocalDate friday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
        Optional<PrayerTime> row = prayerTimeRepository.findByDate(friday);
        JsonNode own = row.map(PrayerTime::getJumuahTimes).orElse(null);
        if (own != null && !own.isNull() && !own.isEmpty()) {
            return new NextJumuah(friday, own, "timetable");
        }
        JsonNode standing = standing();
        return standing == null || standing.isEmpty() ? null : new NextJumuah(friday, standing, "standing");
    }

    /** @param source timetable (that Friday's own times) or standing (the masjid's usual times) */
    public record NextJumuah(LocalDate date, JsonNode slots, String source) {
    }
}

package com.masjidapp.timetable;

import com.masjidapp.entity.PrayerTime;
import com.masjidapp.push.PushTopic;
import com.masjidapp.repository.PrayerTimeRepository;
import com.masjidapp.service.FcmService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Imports a prayer timetable CSV for the current masjid. A preview checks the
 * file and says what would change; an import saves it, all days or none. Days
 * already saved are overwritten, past and future alike.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TimetableImportService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMM yyyy");

    private final PrayerTimeRepository prayerTimeRepository;
    private final FcmService fcmService;
    private final com.masjidapp.security.CurrentAdmin currentAdmin;

    @Transactional(readOnly = true)
    public TimetableImportResult preview(byte[] file) {
        TimetableCsv.Result read = TimetableCsv.read(file);
        int existing = 0;
        for (TimetableCsv.Day day : read.days()) {
            if (prayerTimeRepository.existsByDate(day.date())) {
                existing++;
            }
        }
        return TimetableImportResult.of(read, read.days().size() - existing, existing, false);
    }

    /** Saves every day when the file has no problems; otherwise saves nothing. */
    @Transactional
    public TimetableImportResult importFile(byte[] file) {
        return importFile(file, false);
    }

    /**
     * Saves the file's days. With {@code skipInvalid}, rows with problems are left out and
     * the valid days are saved anyway; without it, any problem means nothing is saved.
     */
    @Transactional
    public TimetableImportResult importFile(byte[] file, boolean skipInvalid) {
        TimetableCsv.Result read = TimetableCsv.read(file);
        if (read.days().isEmpty() || (!read.ok() && !skipInvalid)) {
            return TimetableImportResult.of(read, 0, 0, false);
        }
        String adminName = currentAdmin.name();
        int created = 0;
        int updated = 0;
        for (TimetableCsv.Day day : read.days()) {
            Optional<PrayerTime> existing = prayerTimeRepository.findByDate(day.date());
            PrayerTime row = existing.orElseGet(() -> PrayerTime.builder().date(day.date()).build());
            row.setHijriDate(day.hijriDate());
            row.setPrayers(day.prayers());
            row.setJumuahTimes(day.jumuahTimes());
            row.setUpdatedByName(adminName);
            prayerTimeRepository.save(row);
            if (existing.isPresent()) {
                updated++;
            } else {
                created++;
            }
        }
        TimetableImportResult result = TimetableImportResult.of(read, created, updated, true);
        log.info("Timetable imported: {} days ({} new, {} updated), {} to {}",
                read.days().size(), created, updated, result.firstDate(), result.lastDate());
        notifyMembers(result.firstDate(), result.lastDate());
        return result;
    }

    /** One push for the whole import, on the masjid's prayer-updates topic. */
    private void notifyMembers(LocalDate first, LocalDate last) {
        try {
            String body = first.equals(last)
                    ? "Prayer times for " + DAY.format(first) + " have been updated."
                    : "Prayer times from " + DAY.format(first) + " to " + DAY.format(last) + " have been updated.";
            Map<String, String> data = Map.of(
                    "isUpdate", "true",
                    "updatedMonth", first.toString().substring(0, 7),
                    "fromDate", first.toString(),
                    "toDate", last.toString());
            fcmService.sendToTopic(PushTopic.PRAYER_UPDATES.forCurrentMasjid(), "Prayer Times Updated", body, data);
        } catch (Exception e) {
            log.error("Failed to send timetable import notification: {}", e.getMessage(), e);
        }
    }

    /** What a preview or import found, and what it saved. */
    public record TimetableImportResult(
            int rows,
            boolean ready,
            boolean saved,
            LocalDate firstDate,
            LocalDate lastDate,
            int newDays,
            int updatedDays,
            List<TimetableCsv.Problem> problems) {

        static TimetableImportResult of(TimetableCsv.Result read, int newDays, int updatedDays, boolean saved) {
            List<LocalDate> dates = read.days().stream().map(TimetableCsv.Day::date).toList();
            return new TimetableImportResult(
                    read.days().size(),
                    read.ok(),
                    saved,
                    dates.stream().min(Comparator.naturalOrder()).orElse(null),
                    dates.stream().max(Comparator.naturalOrder()).orElse(null),
                    newDays,
                    updatedDays,
                    read.problems());
        }
    }
}

package com.masjidapp.demo;

import com.masjidapp.email.BrandedEmail;
import com.masjidapp.email.EmailService;
import com.masjidapp.exception.ConflictException;
import com.masjidapp.exception.MARequestException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/** The product site's "Book a demo": which times are free, and booking one. */
@Service
@RequiredArgsConstructor
@Slf4j
public class DemoBookingService {

    /** How long a call is; slots are {@link DemoProperties#minutes()} apart. */
    public static final Duration CALL_LENGTH = Duration.ofMinutes(20);

    /** What can be ticked under "What would you like to talk about?". */
    public static final Set<String> TOPICS = Set.of(
            "Community app", "Dashboard", "Website", "Masjid TV", "Ramadan Mode", "Donations");

    private static final DateTimeFormatter WHEN =
            DateTimeFormatter.ofPattern("EEEE d MMMM 'at' HH:mm", Locale.UK);

    private final DemoBookingRepository repository;
    private final DemoProperties properties;
    private final EmailService emailService;
    private final Clock clock;

    public record Slot(Instant startsAt, String time) {
    }

    public record Day(LocalDate date, List<Slot> slots) {
    }

    public record Booking(Instant startsAt, Instant endsAt, String zone) {
    }

    /** The free times, by day; days with nothing free are left out. */
    @Transactional(readOnly = true)
    public List<Day> slots() {
        ZoneId zone = properties.zoneId();
        Instant earliest = clock.instant().plus(Duration.ofHours(properties.noticeHours()));
        LocalDate today = LocalDate.now(clock.withZone(zone));
        LocalDate last = today.plusDays(properties.daysAhead());
        Set<Instant> booked = repository.findByStartsAtBetween(
                        today.atStartOfDay(zone).toInstant(), last.plusDays(1).atStartOfDay(zone).toInstant())
                .stream().map(DemoBooking::getStartsAt).collect(Collectors.toSet());

        List<Day> days = new ArrayList<>();
        for (LocalDate date = today; !date.isAfter(last); date = date.plusDays(1)) {
            if (date.getDayOfWeek() == DayOfWeek.SATURDAY || date.getDayOfWeek() == DayOfWeek.SUNDAY) continue;
            List<Slot> free = new ArrayList<>();
            for (LocalTime t = properties.firstCall(); !t.isAfter(properties.lastCall());
                 t = t.plusMinutes(properties.minutes())) {
                Instant at = ZonedDateTime.of(date, t, zone).toInstant();
                if (!at.isBefore(earliest) && !booked.contains(at)) {
                    free.add(new Slot(at, t.toString()));
                }
                if (t.plusMinutes(properties.minutes()).isBefore(t)) break; // past midnight
            }
            if (!free.isEmpty()) days.add(new Day(date, free));
        }
        return days;
    }

    /**
     * Books a call. {@code website} is a field people never see: a bot that
     * fills it in is told it worked, and nothing is saved.
     */
    @Transactional
    public Booking book(DemoBookingRequest r) {
        Instant startsAt = r.startsAt();
        Booking answer = new Booking(startsAt, startsAt.plus(CALL_LENGTH), properties.zone());
        if (r.website() != null && !r.website().isBlank()) {
            log.info("Demo booking dropped: honeypot filled");
            return answer;
        }
        boolean offered = slots().stream().flatMap(d -> d.slots().stream())
                .anyMatch(s -> s.startsAt().equals(startsAt));
        if (!offered) {
            if (repository.existsByStartsAt(startsAt)) throw new ConflictException(TAKEN);
            throw MARequestException.forField("startsAt", "That time can’t be booked. Pick another.");
        }
        Set<String> topics = new LinkedHashSet<>();
        if (r.topics() != null) {
            for (String t : r.topics()) {
                if (!TOPICS.contains(t)) throw MARequestException.forField("topics", "Pick from the list");
                topics.add(t);
            }
        }
        DemoBooking booking = DemoBooking.builder()
                .startsAt(startsAt)
                .name(r.name().trim())
                .email(r.email().trim())
                .masjidName(r.masjidName().trim())
                .town(r.town().trim())
                .phone(com.masjidapp.validation.UkFormats.normalizePhone(r.phone()))
                .topics(topics.isEmpty() ? null : String.join(", ", topics))
                .createdAt(clock.instant())
                .build();
        try {
            repository.saveAndFlush(booking);
        } catch (DataIntegrityViolationException e) {
            throw new ConflictException(TAKEN);
        }
        log.info("Demo booked: {} for {}", booking.getId(), startsAt);
        notifyTeam(booking);
        confirm(booking);
        return answer;
    }

    private static final String TAKEN = "Someone has just booked that time. Pick another.";

    private void notifyTeam(DemoBooking b) {
        String to = properties.notifyEmail();
        String body = """
                %s from %s (%s) booked a demo call.

                When: %s (%s)
                Email: %s
                Phone: %s
                Talk about: %s
                """.formatted(b.getName(), b.getMasjidName(), b.getTown(), when(b), properties.zone(),
                b.getEmail(), b.getPhone() == null ? "—" : b.getPhone(),
                b.getTopics() == null ? "—" : b.getTopics());
        if (to == null || to.isBlank()) {
            log.info("Demo booking (no app.demo.notify-email set):\n{}", body);
            return;
        }
        String html = BrandedEmail.teamNotice("New demo call booked",
                b.getName() + " from " + b.getMasjidName() + " (" + b.getTown() + ") booked a demo call.",
                List.of(
                        new BrandedEmail.Detail("When", when(b) + " (" + properties.zone() + ")", false),
                        new BrandedEmail.Detail("Email", b.getEmail(), false),
                        new BrandedEmail.Detail("Phone", b.getPhone() == null ? "—" : b.getPhone(), false),
                        new BrandedEmail.Detail("Talk about", b.getTopics() == null ? "—" : b.getTopics(), false)));
        send(to, "Demo booked: " + b.getMasjidName() + ", " + when(b), body, html);
    }

    private void confirm(DemoBooking b) {
        String body = """
                Assalamu alaikum %s,

                Your Masjid Guide call is booked for %s (UK time). It takes about 20 minutes.
                We'll email you the video link before the call. Bring your questions, and your committee.

                If the time no longer suits, reply to this email and we'll find another.

                The Masjid Guide team
                """.formatted(b.getName(), when(b));
        String html = BrandedEmail.demoBooked(b.getName(), when(b), (int) CALL_LENGTH.toMinutes());
        send(b.getEmail(), "Your Masjid Guide call: " + when(b), body, html);
    }

    private void send(String to, String subject, String body, String html) {
        try {
            emailService.send(to, subject, body, html);
        } catch (RuntimeException e) {
            // The booking stands: the team still sees it in the log and the database.
            log.warn("Demo booking email to {} failed: {}", to, e.getMessage());
        }
    }

    private String when(DemoBooking b) {
        return WHEN.format(b.getStartsAt().atZone(properties.zoneId()));
    }
}

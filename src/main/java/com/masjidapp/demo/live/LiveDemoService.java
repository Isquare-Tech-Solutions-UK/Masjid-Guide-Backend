package com.masjidapp.demo.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Keeps the live demo masjid: creates it (with its shared admin login) when
 * missing, and puts its content back to the sample every few hours.
 *
 * Only the masjid whose slug is {@code app.demo.live.slug} is ever touched, and
 * every delete runs as that masjid (row-level security) with its id in the WHERE.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LiveDemoService {

    /** Tables the demo's visitors write to; emptied on every reset. Children before parents. */
    static final List<String> RESET_TABLES = List.of(
            "announcement_reads", "announcements", "events", "event_series", "donations", "campaigns",
            "prayer_times", "admin_notifications", "audit_logs");

    private static final ZoneId ZONE = ZoneId.of("Europe/London");
    private static final DateTimeFormatter HHMM = DateTimeFormatter.ofPattern("HH:mm");
    /** Dartford: the sample masjid's prayer times are worked out for here. */
    private static final double LATITUDE = 51.446;
    private static final double LONGITUDE = 0.217;

    private final LiveDemoProperties properties;
    private final MasjidRepository masjidRepository;
    private final SettingsRepository settingsRepository;
    private final AdminUserRepository adminUserRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final PasswordEncoder passwordEncoder;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactionTemplate;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public boolean enabled() {
        return properties.enabled();
    }

    public Optional<UUID> demoMasjidId() {
        if (!properties.enabled()) return Optional.empty();
        return TenantContext.runAsRoot(() -> masjidRepository.findBySlug(properties.slug()).map(Masjid::getId));
    }

    /** The next reset: the next whole hour (UK time) that is a multiple of resetHours. */
    public Instant nextReset() {
        ZonedDateTime now = ZonedDateTime.now(clock).withZoneSameInstant(ZONE);
        ZonedDateTime next = now.truncatedTo(ChronoUnit.HOURS).plusHours(1);
        while (next.getHour() % properties.resetHours() != 0) next = next.plusHours(1);
        return next.toInstant();
    }

    /** Whether this hour (UK time) is a reset hour. */
    public boolean isResetHour() {
        return ZonedDateTime.now(clock).withZoneSameInstant(ZONE).getHour() % properties.resetHours() == 0;
    }

    /** Creates the demo masjid and its admin when missing, and makes sure the shared password works. */
    public UUID ensure() {
        return TenantContext.runAsRoot(() -> transactionTemplate.execute(status -> {
            Masjid masjid = masjidRepository.findBySlug(properties.slug()).orElseGet(() -> {
                log.info("Creating the live demo masjid '{}'", properties.slug());
                Masjid created = masjidRepository.save(Masjid.builder()
                        .slug(properties.slug()).name(properties.name()).timezone(ZONE.getId()).build());
                settingsRepository.save(MasjidSettings.builder().masjidId(created.getId()).name(properties.name()).build());
                return created;
            });
            String email = properties.email().trim().toLowerCase();
            AdminUser admin = adminUserRepository.findByEmail(email).orElseGet(() -> adminUserRepository.save(AdminUser.builder()
                    .email(email)
                    .username("live-demo")
                    .fullName("Demo admin")
                    .passwordHash(passwordEncoder.encode(properties.password()))
                    .build()));
            if (!passwordEncoder.matches(properties.password(), admin.getPasswordHash()) || !admin.isActive()) {
                admin.setPasswordHash(passwordEncoder.encode(properties.password()));
                admin.setActive(true);
                admin.setFailedLoginAttempts(0);
                admin.setLockedUntil(null);
                adminUserRepository.save(admin);
            }
            if (membershipRepository.findByAdminUserIdAndMasjidId(admin.getId(), masjid.getId()).isEmpty()) {
                membershipRepository.save(AdminMasjidMembership.builder().adminUserId(admin.getId()).masjidId(masjid.getId())
                        .role(com.masjidapp.entity.MasjidRole.owner).build());
            }
            return masjid.getId();
        }));
    }

    /** Puts the demo masjid back to the sample content. */
    public void reset() {
        UUID masjidId = ensure();
        TenantContext.runAs(masjidId, () -> transactionTemplate.execute(status -> {
            for (String table : RESET_TABLES) {
                jdbc.update("DELETE FROM " + table + " WHERE masjid_id = ?", masjidId);
            }
            resetAdmin();
            resetSettings(masjidId);
            seedPrayerTimes(masjidId);
            seedAnnouncements(masjidId);
            seedEvents(masjidId);
            seedCampaigns(masjidId);
            return null;
        }));
        log.info("Live demo reset; next at {}", nextReset());
    }

    /** Visitors can't change these (see DemoLockInterceptor), but put them back anyway. */
    private void resetAdmin() {
        jdbc.update("UPDATE admin_users SET full_name = 'Demo admin', mobile = NULL, pending_email = NULL, "
                + "pending_email_token_hash = NULL, pending_email_expires_at = NULL, failed_login_attempts = 0, "
                + "locked_until = NULL, is_active = true WHERE email = ?", properties.email().trim().toLowerCase());
    }

    private void resetSettings(UUID masjidId) {
        ObjectNode address = objectMapper.createObjectNode()
                .put("line1", "60 High Street").put("city", properties.town()).put("postcode", "DA1 1DE").put("country", "United Kingdom");
        ObjectNode contact = objectMapper.createObjectNode()
                .put("phone", "01322 000000").put("email", "info@example.org");
        jdbc.update("""
                UPDATE masjid_settings SET name = ?, organisation = ?, about = ?, address = ?::jsonb, contact = ?::jsonb,
                  brand_colour = '#077734', website_enabled = true, website_look = 'classic',
                  website_show_prayer = true, website_show_events = true, website_show_announcements = true,
                  website_show_donate = true, website_show_about = true,
                  tv_theme = 'emerald', tv_show_announcements = true, tv_show_events = true, tv_show_campaign = true,
                  tv_jumuah_mode = true, emergency_message = NULL, emergency_started_at = NULL, emergency_until = NULL,
                  emergency_started_by = NULL, share_message = NULL, updated_at = now()
                WHERE masjid_id = ?""",
                properties.name(), properties.name() + " Trust (sample)",
                "A sample masjid for trying Masjid Guide. Change anything you like: it goes back to this every "
                        + properties.resetHours() + " hours.",
                address.toString(), contact.toString(), masjidId);
        jdbc.update("UPDATE masjids SET name = ? WHERE id = ?", properties.name(), masjidId);
    }

    private void seedPrayerTimes(UUID masjidId) {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        for (LocalDate d = today.minusDays(7); !d.isAfter(today.plusDays(60)); d = d.plusDays(1)) {
            SolarPrayerTimes.Day t = SolarPrayerTimes.of(d, LATITUDE, LONGITUDE, ZONE);
            ObjectNode prayers = objectMapper.createObjectNode();
            prayers.set("fajr", pair(t.fajr(), t.fajr().plusMinutes(30)));
            prayers.putObject("sunrise").put("athan", HHMM.format(t.sunrise()));
            prayers.set("zuhr", pair(t.zuhr(), roundUp(t.zuhr().plusMinutes(20))));
            prayers.set("asr", pair(t.asr(), roundUp(t.asr().plusMinutes(15))));
            prayers.set("maghrib", pair(t.maghrib(), t.maghrib().plusMinutes(5)));
            prayers.set("isha", pair(t.isha(), roundUp(t.isha().plusMinutes(15))));
            String jumuah = null;
            if (d.getDayOfWeek() == DayOfWeek.FRIDAY) {
                ArrayNode slots = objectMapper.createArrayNode();
                slots.addObject().put("khutbah", "12:50").put("jamah", "13:15");
                slots.addObject().put("khutbah", "13:50").put("jamah", "14:10");
                jumuah = slots.toString();
            }
            jdbc.update("INSERT INTO prayer_times (masjid_id, date, prayers, jumuah_times, updated_by_name) "
                    + "VALUES (?, ?, ?::jsonb, ?::jsonb, 'Demo admin')", masjidId, d, prayers.toString(), jumuah);
        }
    }

    private ObjectNode pair(LocalTime athan, LocalTime jamah) {
        return objectMapper.createObjectNode().put("athan", HHMM.format(athan)).put("jamah", HHMM.format(jamah));
    }

    /** Jama'ah on the next quarter hour, as most masjids set it. */
    private static LocalTime roundUp(LocalTime t) {
        int extra = (15 - t.getMinute() % 15) % 15;
        return t.plusMinutes(extra);
    }

    private void seedAnnouncements(UUID masjidId) {
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZONE));
        announcement(masjidId, "Car park closed this Saturday",
                "The car park is closed from 8am to 2pm for resurfacing. Please park on the High Street.", true, now.minusHours(3));
        announcement(masjidId, "New Qur’an classes for children",
                "Weekday classes start next month for ages 6 to 12. Ask at the office to book a place.", false, now.minusDays(1));
        announcement(masjidId, "Winter timetable is ready",
                "The prayer timetable for the next three months is in the app and on the website.", false, now.minusDays(3));
    }

    private void announcement(UUID masjidId, String title, String message, boolean important, LocalDateTime sentAt) {
        jdbc.update("INSERT INTO announcements (masjid_id, title, message, status, is_important, sent_at, sent_by_name, "
                        + "notification_sent, created_at, updated_at) VALUES (?, ?, ?, 'sent'::announcement_status, ?, ?, 'Demo admin', true, ?, ?)",
                masjidId, title, message, important, sentAt, sentAt, sentAt);
    }

    private void seedEvents(UUID masjidId) {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        event(masjidId, "Weekly Tafsir Circle: Surah Al-Kahf", "Imam Yusuf", today.atTime(20, 30), 60, "Main hall", "Class");
        event(masjidId, "Youth Circle: Faith in a Busy World", "Br. Hamza", today.plusDays(2).atTime(19, 30), 90, "Youth room", "Youth");
        event(masjidId, "Family Open Day", "The masjid committee", today.plusDays(9).atTime(11, 0), 240, "Whole masjid", "Community");
    }

    private void event(UUID masjidId, String title, String speaker, LocalDateTime start, int minutes, String venue, String type) {
        jdbc.update("INSERT INTO events (masjid_id, title, speaker, date, end_date, description, venue, status, event_type, "
                        + "published_at, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, 'published'::event_status, ?, now(), now(), now())",
                masjidId, title, speaker, start, start.plusMinutes(minutes),
                "All welcome. Sisters’ space available.", venue, type);
    }

    private void seedCampaigns(UUID masjidId) {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        campaign(masjidId, "Youth Centre Fund", "A space for our young people to learn, play and pray.", "Masjid Development",
                8000, 3360, 84, today.plusDays(12), true);
        campaign(masjidId, "Winter Warmth Appeal", "Blankets, coats and hot meals for families in need this winter.", "Charity & Welfare",
                2500, 1700, 61, today.plusDays(24), false);
        campaign(masjidId, "New Wudu Area", "A bigger, accessible wudu area for brothers and sisters.", "Masjid Development",
                15000, 3720, 95, null, false);
    }

    private void campaign(UUID masjidId, String title, String description, String category, int goal, int raised, int donors,
                          LocalDate end, boolean tv) {
        UUID campaignId = jdbc.queryForObject("INSERT INTO campaigns (masjid_id, title, description, category, status, goal_amount, "
                        + "raised_amount, donor_count, start_date, end_date, show_on_tv, published_at, created_at, updated_at) "
                        + "VALUES (?, ?, ?, ?, 'active'::campaign_status, ?, ?, ?, ?, ?, ?, now(), now(), now()) RETURNING id",
                UUID.class, masjidId, title, description, category, goal, raised, donors,
                LocalDate.now(clock.withZone(ZONE)).minusDays(20), end, tv);
        // Totals everywhere (admin, app, website, TV) come from completed donations,
        // so the demo gets real gifts that add up to its raised amount, spread over
        // the campaign's 20 days so far.
        int each = raised / donors;
        int last = raised - each * (donors - 1);
        jdbc.update("INSERT INTO donations (masjid_id, campaign_id, is_anonymous, amount, total_charged, cover_fee, status, "
                        + "completed_at, created_at, updated_at) "
                        + "SELECT ?, ?, true, a, a, g % 3 = 0, 'completed'::donation_status, t, t, t "
                        + "FROM generate_series(1, ?) g, "
                        + "LATERAL (SELECT CASE WHEN g = ? THEN ? ELSE ? END::numeric AS a, "
                        + "(now() AT TIME ZONE 'UTC') - g * interval '19 days' / ? AS t) x",
                masjidId, campaignId, donors, donors, last, each, donors);
    }
}

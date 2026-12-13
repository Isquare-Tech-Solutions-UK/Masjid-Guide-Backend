package com.masjidapp.home;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class HomeSummaryIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private JdbcTemplate jdbc;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjid;
    private AdminUser admin;

    @BeforeEach
    void setUp() {
        masjid = support.createMasjid("Masjid Home");
        admin = support.createAdmin(masjid);
    }

    @Test
    void summarisesDonationsEventsAndReach() throws Exception {
        LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
        TenantContext.runAs(masjid.getId(), () -> {
            UUID campaign = jdbc.queryForObject("""
                    INSERT INTO campaigns (masjid_id, title, description, category, status, goal_amount, start_date)
                    VALUES (?, 'Roof', 'd', 'development', 'active', 1000, current_date) RETURNING id
                    """, UUID.class, masjid.getId());
            // Minutes, not hours, ago: both must fall on today even just after midnight.
            donation(campaign, "25.00", true, "completed", nowUtc.minusMinutes(1));
            donation(campaign, "15.00", false, "completed", nowUtc.minusMinutes(2));
            donation(campaign, "99.00", false, "failed", nowUtc.minusMinutes(2));
            donation(campaign, "40.00", false, "completed", nowUtc.minusDays(45));

            LocalDateTime local = LocalDateTime.now(java.time.ZoneId.of("Europe/London"));
            event("Soon", "published", local.plusDays(2));
            event("Later", "published", local.plusDays(20));
            event("Draft", "draft", local.plusDays(1));
            event("Past", "published", local.minusDays(3));
            // A repeating event counts once, however many dates it has ahead.
            UUID series = jdbc.queryForObject("""
                    INSERT INTO event_series (masjid_id, frequency, starts_on, generated_until)
                    VALUES (?, 'DAILY', current_date, current_date + 30) RETURNING id
                    """, UUID.class, masjid.getId());
            for (int day : new int[] {1, 3, 10}) {
                jdbc.update("""
                        INSERT INTO events (masjid_id, title, speaker, date, description, venue, status, series_id)
                        VALUES (?, 'Halaqa', 's', ?, 'd', 'v', 'published'::event_status, ?)
                        """, masjid.getId(), local.plusDays(day), series);
            }

            jdbc.update("INSERT INTO devices (masjid_id, installation_id, fcm_token, platform) VALUES (?, 'a', 't', 'android')", masjid.getId());
            jdbc.update("INSERT INTO devices (masjid_id, installation_id, fcm_token, platform) VALUES (?, 'b', 't', 'ios')", masjid.getId());
            UUID news = jdbc.queryForObject("""
                    INSERT INTO announcements (masjid_id, title, message, status, notification_sent, notification_sent_at)
                    VALUES (?, 'News', 'm', 'sent', true, ?) RETURNING id
                    """, UUID.class, masjid.getId(), nowUtc.minusDays(2));
            jdbc.update("INSERT INTO announcement_reads (masjid_id, announcement_id, installation_id, opened_at) VALUES (?, ?, 'a', ?)",
                    masjid.getId(), news, nowUtc.minusDays(2).plusHours(1));
            jdbc.update("INSERT INTO announcement_reads (masjid_id, announcement_id, installation_id, opened_at) VALUES (?, ?, 'b', ?)",
                    masjid.getId(), news, nowUtc.minusDays(1).plusHours(2));
            return null;
        });

        String body = mvc.perform(get("/admin/home/summary").servletPath("/admin/home/summary")
                        .header("Authorization", "Bearer " + token())
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode data = objectMapper.readTree(body).at("/data");

        JsonNode donations = data.at("/donations");
        assertThat(donations.at("/last30Days").size()).isEqualTo(30);
        assertThat(donations.at("/giftsLast30Days").asLong()).isEqualTo(2);
        assertThat(donations.at("/coveredFeeShare").asDouble()).isEqualTo(0.5);
        assertThat(donations.at("/last30Days/29/total").decimalValue()).isEqualByComparingTo("40.00");

        assertThat(data.at("/events/upcoming").asLong()).isEqualTo(3);
        assertThat(data.at("/events/nextSevenDays").asLong()).isEqualTo(2);

        // One of two installs opened within 24 hours.
        assertThat(data.at("/announcementReach/devices").asLong()).isEqualTo(2);
        assertThat(data.at("/announcementReach/last30Days").asDouble()).isEqualTo(0.5);
        assertThat(data.at("/announcementReach/previous30Days").isNull()).isTrue();
    }

    private void donation(UUID campaign, String amount, boolean coverFee, String status, LocalDateTime at) {
        jdbc.update("""
                INSERT INTO donations (masjid_id, campaign_id, amount, total_charged, cover_fee, status, completed_at, created_at)
                VALUES (?, ?, ?::numeric, ?::numeric, ?, ?::donation_status, ?, ?)
                """, masjid.getId(), campaign, amount, amount, coverFee, status, at, at);
    }

    private void event(String title, String status, LocalDateTime at) {
        jdbc.update("""
                INSERT INTO events (masjid_id, title, speaker, date, description, venue, status)
                VALUES (?, ?, 's', ?, 'd', 'v', ?::event_status)
                """, masjid.getId(), title, at, status);
    }

    private String token() throws Exception {
        String body = mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/accessToken").asText();
    }
}

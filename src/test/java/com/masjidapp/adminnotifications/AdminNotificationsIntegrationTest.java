package com.masjidapp.adminnotifications;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.PrayerTime;
import com.masjidapp.repository.PrayerTimeRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The notifications panel: what's listed, read state per admin, missing prayer times, and isolation. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminNotificationsIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private AdminNotificationService service;
    @Autowired private PrayerTimeRepository prayerTimeRepository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private String token;
    private String otherToken;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Notify");
        token = login(support.createAdmin(masjid));
        otherToken = login(support.createAdmin(masjid));
    }

    @Test
    void listsNewestFirstAndReadStateIsPerAdmin() throws Exception {
        UUID campaign = UUID.randomUUID();
        TenantContext.runAs(masjid.getId(), () -> {
            service.record(AdminNotificationService.REMINDER_SENT, "Reminder sent for Tafsir", "Today at 7:00 pm.", UUID.randomUUID());
            service.recordOnce(AdminNotificationService.CAMPAIGN_MILESTONE, "Roof appeal is halfway there", "£500 of £1000 raised so far.", campaign);
            service.recordOnce(AdminNotificationService.CAMPAIGN_MILESTONE, "Roof appeal is halfway there", "£520 of £1000 raised so far.", campaign);
        });

        JsonNode list = data(get("/admin/notifications"), token);
        assertThat(list.at("/items")).hasSize(3);
        assertThat(list.at("/items/0/kind").asText()).isEqualTo(AdminNotificationService.PRAYER_TIMES_MISSING);
        assertThat(list.at("/items/0/action").asText()).isEqualTo("upload_prayer_times");
        assertThat(list.at("/items/1/title").asText()).isEqualTo("Roof appeal is halfway there");
        assertThat(list.at("/unread").asInt()).isEqualTo(3);

        JsonNode read = data(post("/admin/notifications/read-all"), token);
        assertThat(read.at("/unread").asInt()).isEqualTo(1); // the live prayer-times line stays until it's fixed
        assertThat(read.at("/items/1/unread").asBoolean()).isFalse();
        assertThat(data(get("/admin/notifications"), otherToken).at("/unread").asInt()).isEqualTo(3);

        // Another masjid sees none of it.
        Masjid other = support.createMasjid("Masjid Elsewhere");
        AdminUser stranger = support.createAdmin(other);
        JsonNode theirs = objectMapper.readTree(mvc.perform(get("/admin/notifications").servletPath("/admin/notifications")
                        .header("Authorization", "Bearer " + login(stranger, other)).header(TenantResolutionFilter.HEADER, other.getSlug()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
        assertThat(theirs.at("/items")).hasSize(1);
    }

    @Test
    void missingPrayerTimesLineGoesAwayOnceTheWeekIsFilled() throws Exception {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Europe/London"));
        LocalDate gap = today.plusDays(3);
        TenantContext.runAs(masjid.getId(), () -> {
            for (LocalDate d = today.withDayOfMonth(1); d.isBefore(today.plusDays(9)); d = d.plusDays(1)) {
                if (d.equals(gap)) continue;
                prayerTimeRepository.save(PrayerTime.builder().date(d).hijriDate("h")
                        .prayers(objectMapper.createObjectNode()).build());
            }
        });
        JsonNode list = data(get("/admin/notifications"), token);
        assertThat(list.at("/items/0/title").asText()).startsWith("Prayer times missing for ").doesNotContain("today");

        TenantContext.runAs(masjid.getId(), () -> prayerTimeRepository.save(PrayerTime.builder().date(gap)
                .hijriDate("h").prayers(objectMapper.createObjectNode()).build()));
        assertThat(data(get("/admin/notifications"), token).at("/items")).isEmpty();
    }

    @Test
    void aGapEarlierThisMonthIsReportedToo() throws Exception {
        LocalDate today = LocalDate.now(java.time.ZoneId.of("Europe/London"));
        LocalDate first = today.withDayOfMonth(1);
        TenantContext.runAs(masjid.getId(), () -> {
            for (LocalDate d = first.plusDays(1); d.isBefore(today.plusDays(9)); d = d.plusDays(1)) {
                prayerTimeRepository.save(PrayerTime.builder().date(d).hijriDate("h")
                        .prayers(objectMapper.createObjectNode()).build());
            }
        });
        JsonNode item = data(get("/admin/notifications"), token).at("/items/0");
        assertThat(item.at("/kind").asText()).isEqualTo("prayer_times_missing");
        assertThat(item.at("/body").asText()).contains(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale.UK).format(first));
    }

    private JsonNode data(MockHttpServletRequestBuilder request, String bearer) throws Exception {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + bearer).header(TenantResolutionFilter.HEADER, masjid.getSlug());
        String body = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private String login(AdminUser admin) throws Exception {
        return login(admin, masjid);
    }

    private String login(AdminUser admin, Masjid at) throws Exception {
        String body = mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, at.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/accessToken").asText();
    }
}

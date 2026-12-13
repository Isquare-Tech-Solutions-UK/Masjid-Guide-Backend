package com.masjidapp.mg218;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.staff.ConsoleActivity;
import com.masjidapp.tenant.MissingPrayerTimesJob;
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
import java.time.LocalDateTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The backend bugs from testing (MG-218). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TestingBugsIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private ConsoleActivity consoleActivity;
    @Autowired private MissingPrayerTimesJob missingPrayerTimesJob;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser admin;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Testing Bugs");
        admin = support.createAdmin(masjid);
        token = adminToken();
        when(s3Service.uploadEventImages(any())).thenReturn(List.of());
    }

    // B1, B2
    @Test
    void myMasjidChecksTheUkPhoneAndPostcode() throws Exception {
        mvc.perform(admin(post("/admin/settings")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Masjid\",\"contact\":{\"phone\":\"abc\"},\"address\":{\"postcode\":\"ABCDEFG\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details['contact.phone']").exists())
                .andExpect(jsonPath("$.error.details['address.postcode']").exists());

        mvc.perform(admin(post("/admin/settings")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Masjid\",\"contact\":{\"phone\":\"020 7946 0000\"},\"address\":{\"postcode\":\"sw1a1aa\"}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contact.phone").value("020 7946 0000"))
                .andExpect(jsonPath("$.data.address.postcode").value("SW1A 1AA"));
    }

    // B3
    @Test
    void timestampsAreUtcInstantsAndEventTimesStayWallClock() throws Exception {
        JsonNode event = create("Talk", LocalDateTime.of(2030, 6, 1, 19, 30), "published", true);
        assertThat(event.at("/date").asText()).isEqualTo("2030-06-01T19:30:00");
        assertThat(event.at("/createdAt").asText()).endsWith("Z");
    }

    @Test
    void theLoginNamesTheMasjidsTimeZone() throws Exception {
        String body = mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(objectMapper.readTree(body).at("/data/masjid/timezone").asText()).isEqualTo("Europe/London");
    }

    // B6
    @Test
    void eventsOnOneDayAreInStartTimeOrder() throws Exception {
        LocalDate day = LocalDate.now().plusDays(3);
        create("Evening", day.atTime(19, 30), "published", true);
        create("Morning", day.atTime(10, 0), "published", true);
        create("Night", day.atTime(21, 0), "published", true);
        JsonNode list = data(admin(get("/admin/events")));
        List<String> titles = new java.util.ArrayList<>();
        list.at("/content").forEach(e -> titles.add(e.at("/title").asText()));
        assertThat(titles).containsSubsequence("Morning", "Evening", "Night");
    }

    // B12
    @Test
    void aDraftNeedsOnlyATitleAndDateButPublishingNeedsTheRest() throws Exception {
        JsonNode draft = create("Half written", LocalDateTime.now().plusDays(5), "draft", false);
        assertThat(draft.at("/status").asText()).isEqualTo("draft");

        mvc.perform(admin(patch("/admin/events/" + draft.at("/id").asText() + "/status"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"published\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.speaker").value("Speaker is required"))
                .andExpect(jsonPath("$.error.details.description").value("Description is required"));

        var publishBare = multipart("/admin/events");
        publishBare.param("title", "Bare").param("status", "published").param("date", LocalDateTime.now().plusDays(5).toString());
        mvc.perform(admin(publishBare)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.venue").value("Venue is required"));
    }

    // B10
    @Test
    void anAdminsChangesShowInTheActivityLog() throws Exception {
        JsonNode event = create("Logged talk", LocalDateTime.now().plusDays(2), "published", true);
        mvc.perform(admin(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/admin/events/" + event.at("/id").asText()))).andExpect(status().is2xxSuccessful());
        List<String> what = consoleActivity.entries(masjid.getId()).stream()
                .filter(e -> ConsoleActivity.ADMIN_CHANGE.equals(e.type())).map(e -> e.what()).toList();
        assertThat(what).contains("Created the event “Logged talk”", "Deleted the event “Logged talk”");
    }

    // B9
    @Test
    void theDailyCheckReportsAGapOnceAndEmailsTheAdmins() {
        assertThat(missingPrayerTimesJob.check(masjid)).isTrue();
        verify(emailService).send(eq(admin.getEmail()), anyString(), anyString(), anyString());
        clearInvocations(emailService);
        assertThat(missingPrayerTimesJob.check(masjid)).isFalse();
        verify(emailService, never()).send(anyString(), anyString(), anyString());
        verify(emailService, never()).send(anyString(), anyString(), anyString(), anyString());
    }

    private JsonNode create(String title, LocalDateTime date, String status, boolean complete) throws Exception {
        var request = multipart("/admin/events");
        request.param("title", title).param("status", status).param("date", date.toString());
        if (complete) {
            request.param("speaker", "Imam").param("description", "d").param("venue", "Main hall");
        }
        String body = mvc.perform(admin(request)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        return objectMapper.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).at("/data");
    }

    private <T extends MockHttpServletRequestBuilder> T admin(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + token)
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
        return request;
    }

    private String adminToken() throws Exception {
        String body = mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/accessToken").asText();
    }
}

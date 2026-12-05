package com.masjidapp.announcements;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.push.MemberDeviceController;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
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

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What the admin announcement screens need: who sent it to how many, links, counts, and taking it off the website and TV. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AnnouncementAdminIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser admin;
    private String token;
    private String topic;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Announcements Admin");
        admin = support.createAdmin(masjid);
        token = adminToken();
        topic = "m-" + masjid.getId() + "-announcements";
    }

    @Test
    void sendingNowRecordsWhoSentItAndHowManyPhonesItWentTo() throws Exception {
        register("install-a");
        register("install-b");

        JsonNode sent = create("{\"title\":\"Car park closed\",\"message\":\"Use the side entrance.\",\"status\":\"sent\","
                + "\"important\":true,\"link\":\"https://example.org/parking\"}");

        assertThat(sent.at("/status").asText()).isEqualTo("sent");
        assertThat(sent.at("/sentAt").isNull()).isFalse();
        assertThat(sent.at("/sentByName").asText()).isEqualTo(admin.getFullName());
        assertThat(sent.at("/recipientCount").asInt()).isEqualTo(2);
        assertThat(sent.at("/link").asText()).isEqualTo("https://example.org/parking");
        // Important ones carry a warning sign in the push.
        verify(fcmService).sendToTopic(eq(topic), eq("⚠️ Car park closed"), eq("Use the side entrance."), anyMap());

        // Members see the link but not who sent it or the count.
        mvc.perform(member(get("/member/announcements")))
                .andExpect(jsonPath("$.data.content[0].link").value("https://example.org/parking"))
                .andExpect(jsonPath("$.data.content[0].sentByName").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].recipientCount").doesNotExist());
    }

    @Test
    void noPushWhenTheAppIsUnticked() throws Exception {
        JsonNode sent = create("{\"title\":\"Website news\",\"message\":\"Only on the site.\",\"status\":\"sent\",\"showOnApp\":false}");
        assertThat(sent.at("/status").asText()).isEqualTo("sent");
        assertThat(sent.has("recipientCount")).isFalse();
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    void rulesForTitleMessageChannelsAndScheduleTime() throws Exception {
        String longTitle = "x".repeat(61);
        mvc.perform(admin(post("/admin/announcements")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + longTitle + "\",\"message\":\"m\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(admin(post("/admin/announcements")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Nowhere\",\"message\":\"m\",\"showOnApp\":false,\"showOnWebsite\":false,\"showOnTv\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("Choose at least one place to show it: app, website or TV"));
        mvc.perform(admin(post("/admin/announcements")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Late\",\"message\":\"m\",\"status\":\"scheduled\",\"scheduledAt\":\"" + iso(LocalDateTime.now().minusDays(1)) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(admin(post("/admin/announcements")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Bad link\",\"message\":\"m\",\"link\":\"javascript:alert(1)\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sendNowInsteadSendsAScheduledOneAndThenItIsLocked() throws Exception {
        JsonNode scheduled = create("{\"title\":\"Eid prayer times\",\"message\":\"Two jama'ahs.\",\"status\":\"scheduled\",\"scheduledAt\":\""
                + iso(LocalDateTime.now().plusDays(2)) + "\"}");
        String id = scheduled.at("/id").asText();
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());

        mvc.perform(admin(put("/admin/announcements/" + id)).contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"sent\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("sent"))
                .andExpect(jsonPath("$.data.sentByName").value(admin.getFullName()));
        verify(fcmService).sendToTopic(eq(topic), eq("Eid prayer times"), anyString(), anyMap());

        mvc.perform(admin(put("/admin/announcements/" + id)).contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Changed\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("A sent announcement can't be changed. Send a follow-up instead."));
    }

    @Test
    void countsAndTakingASentOneOffTheWebsiteAndTv() throws Exception {
        create("{\"title\":\"Draft one\",\"message\":\"m\"}");
        create("{\"title\":\"Later\",\"message\":\"m\",\"status\":\"scheduled\",\"scheduledAt\":\"" + iso(LocalDateTime.now().plusDays(1)) + "\"}");
        String sent = create("{\"title\":\"Jumuah change\",\"message\":\"m\",\"status\":\"sent\",\"showOnTv\":true}").at("/id").asText();

        mvc.perform(admin(get("/admin/announcements/counts")))
                .andExpect(jsonPath("$.data.all").value(3))
                .andExpect(jsonPath("$.data.draft").value(1))
                .andExpect(jsonPath("$.data.scheduled").value(1))
                .andExpect(jsonPath("$.data.sent").value(1));
        mvc.perform(admin(get("/admin/announcements/counts?search=jumuah")))
                .andExpect(jsonPath("$.data.all").value(1));

        mvc.perform(admin(patch("/admin/announcements/" + sent + "/channels")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showOnWebsite\":false,\"showOnTv\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.showOnApp").value(true))
                .andExpect(jsonPath("$.data.showOnWebsite").value(false))
                .andExpect(jsonPath("$.data.showOnTv").value(false));
        mvc.perform(member(get("/member/announcements?channel=website")))
                .andExpect(jsonPath("$.data.content.length()").value(0));

        // Undo puts it back.
        mvc.perform(admin(patch("/admin/announcements/" + sent + "/channels")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showOnWebsite\":true,\"showOnTv\":true}"))
                .andExpect(jsonPath("$.data.showOnWebsite").value(true));
        mvc.perform(member(get("/member/announcements?channel=website")))
                .andExpect(jsonPath("$.data.content.length()").value(1));
    }

    private static String iso(LocalDateTime t) {
        return t.withNano(0).format(DateTimeFormatter.ISO_LOCAL_DATE_TIME);
    }

    private JsonNode create(String json) throws Exception {
        String body = mvc.perform(admin(post("/admin/announcements")).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private void register(String installationId) throws Exception {
        mvc.perform(member(put("/member/devices/" + installationId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                new MemberDeviceController.RegisterRequest("token-" + installationId, "android", "2.0.0"))))
                .andExpect(status().is2xxSuccessful());
    }

    private <T extends MockHttpServletRequestBuilder> T admin(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + token)
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
        return request;
    }

    private <T extends MockHttpServletRequestBuilder> T member(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("X-API-KEY", API_KEY)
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

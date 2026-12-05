package com.masjidapp.push;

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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** App installs register for their masjid's push topics and report announcement opens. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PushIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private DeviceRepository deviceRepository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjid;
    private AdminUser admin;

    @BeforeEach
    void setUp() {
        masjid = support.createMasjid("Masjid Push");
        admin = support.createAdmin(masjid);
    }

    @Test
    void registeringAnswersWithTheMasjidsOwnTopics() throws Exception {
        String prefix = "m-" + masjid.getId() + "-";
        mvc.perform(register(masjid, "install-0001", "token-a", "android"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.topics.announcements").value(prefix + "announcements"))
                .andExpect(jsonPath("$.data.topics.events").value(prefix + "events"))
                .andExpect(jsonPath("$.data.topics.prayerUpdates").value(prefix + "prayer-updates"));

        // A new token for the same install replaces the old one.
        mvc.perform(register(masjid, "install-0001", "token-b", "ios")).andExpect(status().isOk());
        Device device = TenantContext.runAs(masjid.getId(),
                () -> deviceRepository.findByInstallationId("install-0001").orElseThrow());
        assertThat(device.getFcmToken()).isEqualTo("token-b");
        assertThat(device.getPlatform()).isEqualTo("ios");

        // Another masjid's install with the same id is its own row.
        Masjid other = support.createMasjid("Other");
        mvc.perform(register(other, "install-0001", "token-c", "android")).andExpect(status().isOk());
        assertThat(TenantContext.runAs(masjid.getId(),
                () -> deviceRepository.findByInstallationId("install-0001").orElseThrow().getFcmToken()))
                .isEqualTo("token-b");

        mvc.perform(member(delete("/member/devices/install-0001"), masjid)).andExpect(status().isNoContent());
        assertThat(TenantContext.runAs(masjid.getId(),
                () -> deviceRepository.findByInstallationId("install-0001"))).isEmpty();
    }

    @Test
    void registrationRejectsBadInput() throws Exception {
        mvc.perform(register(masjid, "short", "token", "android")).andExpect(status().isBadRequest());
        mvc.perform(register(masjid, "install-0002", "token", "windows")).andExpect(status().isBadRequest());
        mvc.perform(register(masjid, "install-0002", "", "android")).andExpect(status().isBadRequest());
    }

    @Test
    void opensAreCountedOncePerInstallAndShownToAdmins() throws Exception {
        String sent = createAnnouncement("sent");
        String draft = createAnnouncement("draft");

        mvc.perform(open(masjid, sent, "install-aaaa")).andExpect(status().isNoContent());
        mvc.perform(open(masjid, sent, "install-aaaa")).andExpect(status().isNoContent());
        mvc.perform(open(masjid, sent, "install-bbbb")).andExpect(status().isNoContent());

        // Only sent announcements of the same masjid can be opened.
        mvc.perform(open(masjid, draft, "install-aaaa")).andExpect(status().isNotFound());
        Masjid other = support.createMasjid("Other");
        mvc.perform(open(other, sent, "install-cccc")).andExpect(status().isNotFound());
        mvc.perform(open(masjid, sent, null)).andExpect(status().isBadRequest());

        mvc.perform(admin(get("/admin/announcements/" + sent)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readCount").value(2));
        JsonNode list = objectMapper.readTree(mvc.perform(admin(get("/admin/announcements")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        for (JsonNode item : list.at("/data/content")) {
            long expected = item.get("id").asText().equals(sent) ? 2 : 0;
            assertThat(item.get("readCount").asLong()).isEqualTo(expected);
        }

        // Members never see the count.
        mvc.perform(member(get("/member/announcements/" + sent), masjid))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readCount").doesNotExist());
    }

    @Test
    void sendsGoToTheMasjidsOwnTopic() throws Exception {
        createAnnouncement("sent");
        verify(fcmService).sendToTopic(eq("m-" + masjid.getId() + "-announcements"), anyString(), anyString(), any());
    }

    private String createAnnouncement(String status) throws Exception {
        String body = mvc.perform(admin(post("/admin/announcements"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Hello " + UUID.randomUUID() + "\",\"message\":\"Body\",\"status\":\"" + status + "\"}"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/id").asText();
    }

    private MockHttpServletRequestBuilder register(Masjid target, String installationId, String token, String platform)
            throws Exception {
        return member(put("/member/devices/" + installationId), target)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(
                        new MemberDeviceController.RegisterRequest(token, platform, "2.0.0")));
    }

    private MockHttpServletRequestBuilder open(Masjid target, String announcementId, String installationId) {
        MockHttpServletRequestBuilder request = member(post("/member/announcements/" + announcementId + "/open"), target);
        return installationId == null ? request : request.header(MemberDeviceController.INSTALLATION_HEADER, installationId);
    }

    private MockHttpServletRequestBuilder member(MockHttpServletRequestBuilder request, Masjid target) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        return request.servletPath(path)
                .header("X-API-KEY", API_KEY)
                .header(TenantResolutionFilter.HEADER, target.getSlug());
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) throws Exception {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        return request.servletPath(path)
                .header("Authorization", "Bearer " + adminToken())
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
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

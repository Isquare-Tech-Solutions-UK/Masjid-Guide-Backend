package com.masjidapp.channels;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.service.FcmService;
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

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** App, website & TV: app settings, share details and the store link, and TV screens checking in. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ChannelsIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjid;
    private AdminUser admin;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Channels");
        admin = support.createAdmin(masjid);
        token = adminToken();
    }

    @Test
    void overviewStartsFromTheMasjidAndAppSettingsSave() throws Exception {
        JsonNode o = data(get("/admin/channels"));
        assertThat(o.at("/app/name").asText()).isEqualTo("Masjid Channels");
        assertThat(o.at("/app/status").asText()).isEqualTo("not_started");
        assertThat(o.at("/app/shareMessage").asText()).contains("/links/app/" + masjid.getSlug());
        assertThat(o.at("/website/address").asText()).isEqualTo(masjid.getSlug() + ".masjidguide.com");
        assertThat(o.at("/tv/screens")).isEmpty();
        assertThat(o.at("/plan").asText()).isEqualTo("free");

        JsonNode saved = data(put("/admin/channels/app").contentType(MediaType.APPLICATION_JSON)
                .content("{\"appName\":\" Abu Bakar \",\"brandColour\":\"#0F6E6E\"}"));
        assertThat(saved.at("/app/name").asText()).isEqualTo("Abu Bakar");
        assertThat(saved.at("/app/brandColour").asText()).isEqualTo("#0f6e6e");

        mvc.perform(admin(put("/admin/channels/app")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"appName\":\"A\",\"brandColour\":\"#ff0000\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.brandColour").exists());

        // A colour from before MG-212 is no longer offered to a masjid that doesn't already have it.
        mvc.perform(admin(put("/admin/channels/app")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"appName\":\"A\",\"brandColour\":\"#1d4ed8\"}"))
                .andExpect(status().isBadRequest());

        mvc.perform(member(get("/member/masjid")))
                .andExpect(jsonPath("$.data.appName").value("Abu Bakar"))
                .andExpect(jsonPath("$.data.brandColour").value("#0f6e6e"));
    }

    @Test
    void aNewBrandColourIsPushedToTheMasjidsApps() throws Exception {
        String topic = "m-" + masjid.getId() + "-prayer-updates";
        data(put("/admin/channels/app").contentType(MediaType.APPLICATION_JSON)
                .content("{\"appName\":\"Abu Bakar\",\"brandColour\":\"#1E3A6E\"}"));
        verify(fcmService).sendDataToTopic(topic,
                Map.of("type", "app_settings", "silent", "true", "brandColour", "#1e3a6e"));

        // Saving the same colour again (only the name changed) sends nothing.
        clearInvocations(fcmService);
        data(put("/admin/channels/app").contentType(MediaType.APPLICATION_JSON)
                .content("{\"appName\":\"Abu Bakr\",\"brandColour\":\"#1e3a6e\"}"));
        verify(fcmService, never()).sendDataToTopic(anyString(), anyMap());

        // A rejected colour sends nothing either.
        mvc.perform(admin(put("/admin/channels/app")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"appName\":\"A\",\"brandColour\":\"#ff0000\"}"))
                .andExpect(status().isBadRequest());
        verify(fcmService, never()).sendDataToTopic(any(), any());
    }

    @Test
    void storeLinksAreCheckedAndTheQrLinkOpensTheRightStore() throws Exception {
        mvc.perform(admin(put("/admin/channels/app/share")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"appStoreUrl\":\"https://example.com/app\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.appStoreUrl").exists());

        data(put("/admin/channels/app/share").contentType(MediaType.APPLICATION_JSON)
                .content("{\"appStoreUrl\":\"https://apps.apple.com/app/id1\",\"playStoreUrl\":\"https://play.google.com/store/apps/details?id=x\",\"shareMessage\":\"Get it\"}"));

        String path = "/links/app/" + masjid.getSlug();
        mvc.perform(get(path).servletPath(path).header("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0)"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://apps.apple.com/app/id1"));
        mvc.perform(get(path).servletPath(path).header("User-Agent", "Mozilla/5.0 (Linux; Android 14)"))
                .andExpect(status().isFound())
                .andExpect(header().string("Location", "https://play.google.com/store/apps/details?id=x"));
        String missing = "/links/app/no-such-masjid";
        mvc.perform(get(missing).servletPath(missing)).andExpect(status().isNotFound());
    }

    @Test
    void aPairedTvBecomesAScreenThatChecksIn() throws Exception {
        String start = "/member/tv/pairing";
        JsonNode started = objectMapper.readTree(mvc.perform(post(start).servletPath(start).header("X-API-KEY", API_KEY))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).at("/data");
        data(post("/admin/tv/pair").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + started.at("/code").asText() + "\"}"));

        JsonNode o = data(get("/admin/channels"));
        assertThat(o.at("/tv/screens")).hasSize(1);
        assertThat(o.at("/tv/screens/0/name").asText()).isEqualTo("Screen 1");
        assertThat(o.at("/tv/screens/0/online").asBoolean()).isTrue();

        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", started.at("/pollToken").asText()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Screen 1"));
        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", "wrong"))
                .andExpect(status().isNotFound());
    }

    @Test
    void websiteLookAndSectionsSaveAndSwitchingOnIsRecorded() throws Exception {
        JsonNode o = data(get("/admin/channels"));
        assertThat(o.at("/website/enabled").asBoolean()).isFalse();
        assertThat(o.at("/website/look").asText()).isEqualTo("classic");
        assertThat(o.at("/website/sections/donate").asBoolean()).isTrue();

        mvc.perform(admin(put("/admin/channels/website")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"look\":\"neon\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.look").exists());

        JsonNode saved = data(put("/admin/channels/website").contentType(MediaType.APPLICATION_JSON)
                .content("{\"look\":\"Heritage\",\"sections\":{\"prayerTimes\":true,\"events\":true,"
                        + "\"announcements\":false,\"donate\":false,\"about\":true}}"));
        assertThat(saved.at("/website/look").asText()).isEqualTo("heritage");
        assertThat(saved.at("/website/sections/announcements").asBoolean()).isFalse();

        JsonNode on = data(post("/admin/channels/website/on"));
        assertThat(on.at("/website/enabled").asBoolean()).isTrue();
        assertThat(on.at("/website/publishedAt").isNull()).isFalse();
        assertThat(on.at("/website/publishedBy").asText()).isNotBlank();

        mvc.perform(member(get("/member/website")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.look").value("heritage"))
                .andExpect(jsonPath("$.data.address").value(masjid.getSlug() + ".masjidguide.com"))
                .andExpect(jsonPath("$.data.sections.donate").value(false))
                .andExpect(jsonPath("$.data.appStoreUrl").value(org.hamcrest.Matchers.nullValue()));

        data(put("/admin/channels/app/share").contentType(MediaType.APPLICATION_JSON)
                .content("{\"appStoreUrl\":\"https://apps.apple.com/app/id1\"}"));
        mvc.perform(member(get("/member/website")))
                .andExpect(jsonPath("$.data.appStoreUrl").value("https://apps.apple.com/app/id1"))
                .andExpect(jsonPath("$.data.playStoreUrl").value(org.hamcrest.Matchers.nullValue()));

        JsonNode off = data(post("/admin/channels/website/off"));
        assertThat(off.at("/website/enabled").asBoolean()).isFalse();
        assertThat(off.at("/website/look").asText()).isEqualTo("heritage");
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        String body = mvc.perform(admin(request)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private <T extends MockHttpServletRequestBuilder> T admin(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + token).header(TenantResolutionFilter.HEADER, masjid.getSlug());
        return request;
    }

    private <T extends MockHttpServletRequestBuilder> T member(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("X-API-KEY", API_KEY).header(TenantResolutionFilter.HEADER, masjid.getSlug());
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

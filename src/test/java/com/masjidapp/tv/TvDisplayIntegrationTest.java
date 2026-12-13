package com.masjidapp.tv;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.contentchange.PagesRevalidator;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Masjid TV settings: what screens show, theme, rename and remove, and the emergency message. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TvDisplayIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private PagesRevalidator pagesRevalidator;

    private Masjid masjid;
    private AdminUser admin;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Screens");
        admin = support.createAdmin(masjid);
        token = adminToken();
    }

    @Test
    void displayAndThemeReachTheScreenAtItsNextCheckIn() throws Exception {
        String screenToken = pairScreen();
        JsonNode o = data(get("/admin/tv"));
        assertThat(o.at("/theme").asText()).isEqualTo("emerald");
        assertThat(o.at("/display/nightMode").asBoolean()).isTrue();
        assertThat(o.at("/display/showEvents").asBoolean()).isTrue();
        assertThat(o.at("/emergency").isNull()).isTrue();

        data(put("/admin/tv/display").contentType(MediaType.APPLICATION_JSON)
                .content("{\"showAnnouncements\":true,\"showEvents\":false,\"showCampaign\":true,\"nightMode\":false}"));
        data(put("/admin/tv/theme").contentType(MediaType.APPLICATION_JSON).content("{\"theme\":\"Midnight\"}"));
        mvc.perform(admin(put("/admin/tv/theme")).contentType(MediaType.APPLICATION_JSON).content("{\"theme\":\"pink\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.theme").exists());

        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", screenToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.theme").value("midnight"))
                .andExpect(jsonPath("$.data.display.showEvents").value(false))
                .andExpect(jsonPath("$.data.display.nightMode").value(false));
    }

    @Test
    void nightModePersistsAcrossOtherDisplayChangesAndCanBeRestored() throws Exception {
        assertThat(saveDisplay("nightMode", false)).isFalse();
        assertThat(saveDisplay("jumuahMode", true)).isFalse();
        assertThat(saveDisplay("nightMode", true)).isTrue();
    }

    private boolean saveDisplay(String option, boolean value) throws Exception {
        String body = """
                {"showAnnouncements":true,"showEvents":true,"showCampaign":true,"%s":%s}
                """.formatted(option, value);
        return data(put("/admin/tv/display").contentType(MediaType.APPLICATION_JSON).content(body))
                .requiredAt("/display/nightMode").booleanValue();
    }

    @Test
    void aScreenCanBeRenamedAndRemoved() throws Exception {
        String screenToken = pairScreen("Entrance");
        JsonNode before = data(get("/admin/tv"));
        assertThat(before.at("/screens/0/name").asText()).isEqualTo("Entrance");
        String id = before.at("/screens/0/id").asText();

        JsonNode renamed = data(patch("/admin/tv/screens/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\" Main hall \"}"));
        assertThat(renamed.at("/screens/0/name").asText()).isEqualTo("Main hall");
        mvc.perform(admin(patch("/admin/tv/screens/" + id)).contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest());

        JsonNode removed = data(delete("/admin/tv/screens/" + id));
        assertThat(removed.at("/screens")).isEmpty();
        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", screenToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void eachScreenHasALayoutSetInTheAdminOrOnTheTv() throws Exception {
        String screenToken = pairScreen("Main hall");
        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", screenToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.layout").value("classic"))
                .andExpect(jsonPath("$.data.masjidName").value(masjid.getName()));

        String id = data(get("/admin/tv")).at("/screens/0/id").asText();
        JsonNode big = data(patch("/admin/tv/screens/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"layout\":\"Big\"}"));
        assertThat(big.at("/screens/0/layout").asText()).isEqualTo("big");
        assertThat(big.at("/screens/0/name").asText()).isEqualTo("Main hall");
        mvc.perform(admin(patch("/admin/tv/screens/" + id)).contentType(MediaType.APPLICATION_JSON).content("{\"layout\":\"huge\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.layout").exists());
        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", screenToken))
                .andExpect(jsonPath("$.data.layout").value("big"));

        // From the TV's own menu: syncs back to the admin.
        mvc.perform(member(patch("/member/tv/screen")).header("X-Screen-Token", screenToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Women's hall\",\"layout\":\"classic\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Women's hall"))
                .andExpect(jsonPath("$.data.layout").value("classic"));
        JsonNode after = data(get("/admin/tv"));
        assertThat(after.at("/screens/0/name").asText()).isEqualTo("Women's hall");
        assertThat(after.at("/screens/0/layout").asText()).isEqualTo("classic");
        mvc.perform(member(patch("/member/tv/screen")).header("X-Screen-Token", "not-a-screen")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"layout\":\"big\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void theTvCanDisconnectItself() throws Exception {
        String screenToken = pairScreen("Main hall");
        assertThat(data(get("/admin/tv")).at("/screens").size()).isEqualTo(1);

        mvc.perform(member(delete("/member/tv/screen")).header("X-Screen-Token", screenToken))
                .andExpect(status().isOk());

        assertThat(data(get("/admin/tv")).at("/screens").size()).isZero();
        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", screenToken))
                .andExpect(status().isNotFound());
        mvc.perform(member(delete("/member/tv/screen")).header("X-Screen-Token", screenToken))
                .andExpect(status().isNotFound());
    }

    @Test
    void anEmergencyMessageCoversTheScreensUntilStopped() throws Exception {
        String screenToken = pairScreen();
        mvc.perform(admin(post("/admin/tv/emergency")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Fire alarm\",\"minutes\":7}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.minutes").exists());

        JsonNode o = data(post("/admin/tv/emergency").contentType(MediaType.APPLICATION_JSON)
                .content("{\"message\":\"Fire alarm — please leave calmly\",\"minutes\":null,\"notifyApp\":true}"));
        assertThat(o.at("/emergency/message").asText()).isEqualTo("Fire alarm — please leave calmly");
        assertThat(o.at("/emergency/until").isNull()).isTrue();
        assertThat(o.at("/emergency/startedBy").asText()).isNotBlank();
        verify(fcmService).sendToTopic(anyString(), eq("Masjid Screens"), eq("Fire alarm — please leave calmly"), anyMap());

        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", screenToken))
                .andExpect(jsonPath("$.data.emergency.message").value("Fire alarm — please leave calmly"));

        assertThat(data(delete("/admin/tv/emergency")).at("/emergency").isNull()).isTrue();
        mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", screenToken))
                .andExpect(jsonPath("$.data.emergency").doesNotExist());
    }

    @Test
    void savingWhatTheScreenShowsRaisesTheContentVersionButCheckingInDoesNot() throws Exception {
        String screenToken = pairScreen();
        long first = contentVersion(screenToken);
        assertThat(contentVersion(screenToken)).isEqualTo(first);

        clearInvocations(pagesRevalidator);
        mvc.perform(admin(post("/admin/announcements")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Iftar tonight\",\"message\":\"After Maghrib\"}"))
                .andExpect(status().isCreated());
        long afterAnnouncement = contentVersion(screenToken);
        assertThat(afterAnnouncement).isGreaterThan(first);
        verify(pagesRevalidator).revalidate(masjid.getSlug());

        data(put("/admin/tv/theme").contentType(MediaType.APPLICATION_JSON).content("{\"theme\":\"teal\"}"));
        assertThat(contentVersion(screenToken)).isGreaterThan(afterAnnouncement);

        clearInvocations(pagesRevalidator);
        long settled = contentVersion(screenToken);
        assertThat(contentVersion(screenToken)).isEqualTo(settled);
        verify(pagesRevalidator, never()).revalidate(anyString());
    }

    private long contentVersion(String screenToken) throws Exception {
        String body = mvc.perform(member(post("/member/tv/heartbeat")).header("X-Screen-Token", screenToken))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/contentVersion").asLong();
    }

    private String pairScreen() throws Exception {
        return pairScreen(null);
    }

    private String pairScreen(String name) throws Exception {
        String start = "/member/tv/pairing";
        JsonNode started = objectMapper.readTree(mvc.perform(post(start).servletPath(start).header("X-API-KEY", API_KEY))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).at("/data");
        data(post("/admin/tv/pair").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"" + started.at("/code").asText() + "\""
                        + (name == null ? "" : ",\"name\":\"" + name + "\"") + "}"));
        return started.at("/pollToken").asText();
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

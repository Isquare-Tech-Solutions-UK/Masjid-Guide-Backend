package com.masjidapp.content;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Admins choose where events and announcements show; members ask for their channel. */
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
    @MockitoBean private S3Service s3Service;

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
    void announcementsShowOnTheirChannelsWithImportantFirst() throws Exception {
        String everywhere = announcement("{\"title\":\"Everywhere\",\"message\":\"m\",\"status\":\"sent\"}");
        String notOnTv = announcement("{\"title\":\"Not on TV\",\"message\":\"m\",\"status\":\"sent\",\"showOnTv\":false,\"important\":true}");

        assertThat(titles(memberList("/member/announcements", "app"))).containsExactly("Not on TV", "Everywhere");
        assertThat(titles(memberList("/member/announcements", "tv"))).containsExactly("Everywhere");
        assertThat(titles(memberList("/member/announcements", null))).containsExactly("Not on TV", "Everywhere");

        mvc.perform(admin(get("/admin/announcements/" + notOnTv)))
                .andExpect(jsonPath("$.data.showOnApp").value(true))
                .andExpect(jsonPath("$.data.showOnTv").value(false))
                .andExpect(jsonPath("$.data.important").value(true));

        // A sent one can still come off the website; only what is named changes.
        mvc.perform(admin(patch("/admin/announcements/" + everywhere + "/channels")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"showOnWebsite\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.showOnWebsite").value(false))
                .andExpect(jsonPath("$.data.showOnTv").value(true))
                .andExpect(jsonPath("$.data.important").value(false));
        assertThat(titles(memberList("/member/announcements", "website"))).containsExactly("Not on TV");

        mvc.perform(member(get("/member/announcements")).param("channel", "radio")).andExpect(status().isBadRequest());
    }

    @Test
    void eventsShowOnTheirChannels() throws Exception {
        mvc.perform(admin(multipart("/admin/events"))
                        .param("title", "Website only off").param("speaker", "S").param("date", "2030-01-01T18:00:00")
                        .param("description", "d").param("venue", "Main hall").param("status", "published")
                        .param("showOnWebsite", "false"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.showOnWebsite").value(false))
                .andExpect(jsonPath("$.data.showOnApp").value(true));

        assertThat(titles(memberList("/member/events", "app"))).containsExactly("Website only off");
        assertThat(titles(memberList("/member/events", "tv"))).containsExactly("Website only off");
        assertThat(titles(memberList("/member/events", "website"))).isEmpty();
    }

    private String announcement(String json) throws Exception {
        String body = mvc.perform(admin(post("/admin/announcements")).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/id").asText();
    }

    private JsonNode memberList(String path, String channel) throws Exception {
        MockHttpServletRequestBuilder request = member(get(path));
        if (channel != null) {
            request.param("channel", channel);
        }
        return objectMapper.readTree(mvc.perform(request).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).at("/data/content");
    }

    private static List<String> titles(JsonNode content) {
        List<String> titles = new ArrayList<>();
        content.forEach(item -> titles.add(item.get("title").asText()));
        return titles;
    }

    private MockHttpServletRequestBuilder member(MockHttpServletRequestBuilder request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        return request.servletPath(path).header("X-API-KEY", API_KEY)
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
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

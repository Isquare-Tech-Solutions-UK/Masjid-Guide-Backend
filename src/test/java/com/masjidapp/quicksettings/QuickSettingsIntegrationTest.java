package com.masjidapp.quicksettings;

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

import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Quick settings: event types and campaign categories, switched off, renamed and added. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuickSettingsIntegrationTest {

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
        masjid = support.createMasjid("Masjid Quick");
        admin = support.createAdmin(masjid);
        token = adminToken();
    }

    @Test
    void eventTypesSwitchOffRenameAndAdd() throws Exception {
        JsonNode q = data(get("/admin/quick-settings"));
        assertThat(q.at("/eventTypes")).hasSize(7);
        assertThat(q.at("/eventTypes/0/name").asText()).isEqualTo("Talk");
        assertThat(q.at("/maxEventTypes").asInt()).isEqualTo(10);

        createEvent("Tafsir", LocalDateTime.now().plusDays(3), "Talk");

        mvc.perform(admin(patch("/admin/quick-settings/event-types")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Talk\",\"on\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.on").exists());

        JsonNode off = data(patch("/admin/quick-settings/event-types").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Other\",\"on\":false}"));
        assertThat(off.at("/eventTypes/6/on").asBoolean()).isFalse();
        mvc.perform(admin(get("/admin/settings/event-types")))
                .andExpect(jsonPath("$.data.types.length()").value(6));

        JsonNode renamed = data(patch("/admin/quick-settings/event-types").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"talk\",\"newName\":\"Lecture\"}"));
        assertThat(renamed.at("/eventTypes/0/name").asText()).isEqualTo("Lecture");
        assertThat(renamed.at("/eventTypes/0/upcomingEvents").asLong()).isEqualTo(1);

        JsonNode added = data(post("/admin/quick-settings/event-types").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Janazah\"}"));
        assertThat(added.at("/eventTypes")).hasSize(8);
        mvc.perform(admin(post("/admin/quick-settings/event-types")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"janazah\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.name").exists());
    }

    @Test
    void categoriesSwitchOffRenameAndAddUpToSix() throws Exception {
        data(post("/admin/quick-settings/categories").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Masjid development\"}"));
        data(post("/admin/quick-settings/categories").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Help a brother or sister\"}"));
        createCampaign("Roof", "Masjid development");

        JsonNode q = data(get("/admin/quick-settings"));
        assertThat(q.at("/categories/0/campaigns").asLong()).isEqualTo(1);
        assertThat(q.at("/categories/0/liveCampaigns").asLong()).isEqualTo(1);

        mvc.perform(admin(patch("/admin/quick-settings/categories")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Masjid development\",\"on\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.on").exists());

        JsonNode off = data(patch("/admin/quick-settings/categories").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Help a brother or sister\",\"on\":false}"));
        assertThat(off.at("/categories/1/on").asBoolean()).isFalse();
        mvc.perform(member(get("/member/donation-cause")))
                .andExpect(jsonPath("$.data.cause.length()").value(1));

        JsonNode renamed = data(patch("/admin/quick-settings/categories").contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\":\"Masjid development\",\"newName\":\"Building fund\"}"));
        assertThat(renamed.at("/categories/0/name").asText()).isEqualTo("Building fund");
        assertThat(renamed.at("/categories/0/campaigns").asLong()).isEqualTo(1);

        for (String name : new String[]{"A", "B", "C", "D"}) {
            data(post("/admin/quick-settings/categories").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"" + name + "\"}"));
        }
        mvc.perform(admin(post("/admin/quick-settings/categories")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Seventh\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.name").exists());
    }

    private void createEvent(String title, LocalDateTime date, String type) throws Exception {
        var request = multipart("/admin/events");
        request.param("title", title).param("speaker", "Imam").param("description", "d")
                .param("venue", "Main hall").param("status", "published").param("date", date.withNano(0).toString())
                .param("type", type);
        mvc.perform(admin(request)).andExpect(status().isCreated());
    }

    private void createCampaign(String title, String category) throws Exception {
        String json = "{\"title\":\"" + title + "\",\"description\":\"x\",\"category\":\"" + category + "\",\"goalAmount\":1000,"
                + "\"startDate\":\"" + LocalDate.now() + "\",\"status\":\"active\"}";
        mvc.perform(admin(post("/admin/campaigns")).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated());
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

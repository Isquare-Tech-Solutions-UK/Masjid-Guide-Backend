package com.masjidapp.events;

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

import java.time.LocalDateTime;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Event types, the publish and update pushes, and the counts behind the list's filter tabs. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EventAdminIntegrationTest {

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
        masjid = support.createMasjid("Masjid Events Admin");
        admin = support.createAdmin(masjid);
        token = adminToken();
        topic = "m-" + masjid.getId() + "-events";
        when(s3Service.uploadEventImages(any())).thenReturn(List.of());
    }

    @Test
    void typesStartWithTheDefaultsAndANewTypeOnAnEventIsAdded() throws Exception {
        mvc.perform(admin(get("/admin/settings/event-types")))
                .andExpect(jsonPath("$.data.types.length()").value(7))
                .andExpect(jsonPath("$.data.types[0]").value("Talk"));

        JsonNode event = create("Tafsir", LocalDateTime.now().plusDays(2), "draft", "workshop");
        // A type typed in another case keeps the saved spelling; a new one is added at the end.
        org.assertj.core.api.Assertions.assertThat(event.at("/type").asText()).isEqualTo("workshop");
        JsonNode talk = create("Talk night", LocalDateTime.now().plusDays(2), "draft", "TALK");
        org.assertj.core.api.Assertions.assertThat(talk.at("/type").asText()).isEqualTo("Talk");
        mvc.perform(admin(get("/admin/settings/event-types")))
                .andExpect(jsonPath("$.data.types.length()").value(8))
                .andExpect(jsonPath("$.data.types[7]").value("workshop"));

        mvc.perform(admin(put("/admin/settings/event-types")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"types\":[\"A\",\"B\",\"C\",\"D\",\"E\",\"F\",\"G\",\"H\",\"I\",\"J\"]}"))
                .andExpect(status().isOk());
        mvc.perform(admin(post("/admin/settings/event-types")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"K\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(admin(put("/admin/settings/event-types")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"types\":[\"Talk\",\"talk\"]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void publishingTellsPeopleOnceAndAnEditOnlyWhenAsked() throws Exception {
        LocalDateTime when = LocalDateTime.now().plusDays(3).withHour(18).withMinute(30).withSecond(0).withNano(0);
        String draft = create("Parents evening", when, "draft", "Talk").at("/id").asText();
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());

        mvc.perform(admin(patch("/admin/events/" + draft + "/status")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"published\"}"))
                .andExpect(status().isOk());
        verify(fcmService).sendToTopic(eq(topic), eq("New event: Parents evening"), anyString(), anyMap());
        clearInvocations(fcmService);

        mvc.perform(admin(update(draft).param("venue", "Main hall")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.createdByName").value(admin.getFullName()));
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());

        mvc.perform(admin(update(draft).param("venue", "Hall 2").param("notifyMembers", "true")))
                .andExpect(status().isOk());
        verify(fcmService).sendToTopic(eq(topic), eq("Event updated: Parents evening"), anyString(), anyMap());
        clearInvocations(fcmService);

        // Not shown in the app: no push even when published.
        var hidden = multipart("/admin/events");
        hidden.param("title", "Website only").param("speaker", "Imam").param("description", "d")
                .param("venue", "Hall").param("status", "published").param("date", when.toString()).param("showOnApp", "false");
        mvc.perform(admin(hidden)).andExpect(status().isCreated());
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    void countsTreatAnEndedPublishedEventAsCompletedAndCancelRecordsWho() throws Exception {
        create("Past talk", LocalDateTime.now().minusDays(5), "published", null);
        create("Next talk", LocalDateTime.now().plusDays(5), "published", null);
        create("Idea", LocalDateTime.now().plusDays(9), "draft", null);
        String gone = create("Picnic", LocalDateTime.now().plusDays(4), "published", null).at("/id").asText();
        mvc.perform(admin(post("/admin/events/" + gone + "/cancel"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cancelledByName").value(admin.getFullName()));

        mvc.perform(admin(get("/admin/events/counts")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.all").value(4))
                .andExpect(jsonPath("$.data.published").value(1))
                .andExpect(jsonPath("$.data.completed").value(1))
                .andExpect(jsonPath("$.data.draft").value(1))
                .andExpect(jsonPath("$.data.cancelled").value(1));
        mvc.perform(admin(get("/admin/events")).param("status", "completed"))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].title").value("Past talk"));

        // Members never see admin names.
        mvc.perform(get("/member/events/" + gone).servletPath("/member/events/" + gone)
                        .header("X-API-KEY", "test-member-key").header(TenantResolutionFilter.HEADER, masjid.getSlug()))
                .andExpect(jsonPath("$.data.cancelledByName").doesNotExist())
                .andExpect(jsonPath("$.data.createdByName").doesNotExist());
    }

    private JsonNode create(String title, LocalDateTime date, String status, String type) throws Exception {
        var request = multipart("/admin/events");
        request.param("title", title).param("speaker", "Imam").param("description", "d")
                .param("venue", "Main hall").param("status", status).param("date", date.toString());
        if (type != null) {
            request.param("type", type);
        }
        String body = mvc.perform(admin(request)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private MockHttpServletRequestBuilder update(String id) {
        var request = multipart("/admin/events/" + id);
        request.with(r -> {
            r.setMethod("PUT");
            return r;
        });
        return request;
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

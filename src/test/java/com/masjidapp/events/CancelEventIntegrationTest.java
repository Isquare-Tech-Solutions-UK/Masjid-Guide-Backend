package com.masjidapp.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Event;
import com.masjidapp.entity.EventStatus;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.EventRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Cancelling an event keeps it, marked cancelled, and tells members once. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CancelEventIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private EventRepository eventRepository;
    @Autowired private EventSeriesService seriesService;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser admin;
    private String token;
    private LocalDateTime soon;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Cancel");
        admin = support.createAdmin(masjid);
        token = adminToken();
        soon = LocalDateTime.now().plusDays(3).withHour(19).withMinute(30).withSecond(0).withNano(0);
        when(s3Service.uploadEventImages(any())).thenReturn(List.of());
    }

    @Test
    void cancellingAPublishedEventTellsMembersOnceAndKeepsItMarked() throws Exception {
        String id = create("Family picnic", soon, "published", null).at("/id").asText();

        mvc.perform(admin(post("/admin/events/" + id + "/cancel")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Heavy rain is forecast.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("cancelled"))
                .andExpect(jsonPath("$.data.cancelReason").value("Heavy rain is forecast."))
                .andExpect(jsonPath("$.data.cancelledAt").isNotEmpty());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, String>> data = ArgumentCaptor.forClass(Map.class);
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(fcmService).sendToTopic(eq("m-" + masjid.getId() + "-events"), eq("Cancelled: Family picnic"),
                body.capture(), data.capture());
        assertThat(body.getValue()).endsWith("is cancelled. Heavy rain is forecast.");
        assertThat(data.getValue()).containsEntry("type", "event_cancelled").containsEntry("id", id);

        // Listed by default with its status; false leaves it out.
        assertThat(titles(memberList(null))).containsExactly("Family picnic");
        assertThat(titles(memberList(false))).isEmpty();
        mvc.perform(member(get("/member/events/" + id)))
                .andExpect(jsonPath("$.data.status").value("cancelled"));

        mvc.perform(admin(post("/admin/events/" + id + "/cancel")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("This event is already cancelled"));
    }

    @Test
    void noPushWhenAskedNotToOrWhenMembersNeverSawIt() throws Exception {
        String quiet = create("Quiet one", soon, "published", null).at("/id").asText();
        clearInvocations(fcmService); // publishing it sent a "New event" push
        mvc.perform(admin(post("/admin/events/" + quiet + "/cancel")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notifyMembers\":false}"))
                .andExpect(status().isOk());
        String draft = create("Draft one", soon, "draft", null).at("/id").asText();
        mvc.perform(admin(post("/admin/events/" + draft + "/cancel"))).andExpect(status().isOk());

        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());
        // A draft that was never published stays out of member lists.
        assertThat(titles(memberList(null))).containsExactly("Quiet one");
    }

    @Test
    void anEventThatHasHappenedCannotBeCancelled() throws Exception {
        String id = create("Last week", LocalDateTime.now().minusDays(7), "published", null).at("/id").asText();
        mvc.perform(admin(post("/admin/events/" + id + "/cancel")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value("This event has already happened"));
    }

    @Test
    void cancellingAnOccurrenceAndEveryLaterOneEndsTheSeries() throws Exception {
        JsonNode first = create("Weekly class", soon, "published", "weekly");
        UUID seriesId = UUID.fromString(first.at("/repeat/seriesId").asText());
        List<Event> all = occurrences(seriesId);

        mvc.perform(admin(post("/admin/events/" + all.get(2).getId() + "/cancel"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"andFollowing\":true}"))
                .andExpect(status().isOk());

        List<Event> after = occurrences(seriesId);
        assertThat(after).hasSameSizeAs(all);
        assertThat(after.subList(0, 2)).allSatisfy(e -> assertThat(e.getStatus()).isEqualTo(EventStatus.published));
        assertThat(after.subList(2, after.size())).allSatisfy(e -> assertThat(e.getStatus()).isEqualTo(EventStatus.cancelled));
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(fcmService).sendToTopic(anyString(), eq("Cancelled: Weekly class"), body.capture(), anyMap());
        assertThat(body.getValue()).startsWith("From ").endsWith("every session is cancelled.");

        int more = TenantContext.runAs(masjid.getId(), () -> seriesService.extendAll(java.time.LocalDate.now().plusDays(60)));
        assertThat(more).isZero();
    }

    @Test
    void upcomingEventsComeSoonestFirst() throws Exception {
        create("Later", soon.plusDays(10), "published", null);
        create("Sooner", soon, "published", null);
        create("Middle", soon.plusDays(5), "published", null);
        JsonNode list = objectMapper.readTree(mvc.perform(member(get("/member/events")).param("status", "upcoming"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data/content");
        assertThat(titles(list)).containsExactly("Sooner", "Middle", "Later");
    }

    private JsonNode create(String title, LocalDateTime date, String status, String repeat) throws Exception {
        var request = multipart("/admin/events");
        request.param("title", title).param("speaker", "Imam").param("description", "d")
                .param("venue", "Main hall").param("status", status).param("date", date.toString());
        if (repeat != null) {
            request.param("repeat", repeat).param("repeatCount", "5");
        }
        String body = mvc.perform(admin(request)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private List<Event> occurrences(UUID seriesId) {
        return TenantContext.runAs(masjid.getId(), () -> eventRepository.findBySeriesIdAndDateAfterOrderByDateAsc(
                seriesId, LocalDateTime.of(2000, 1, 1, 0, 0)));
    }

    private JsonNode memberList(Boolean includeCancelled) throws Exception {
        MockHttpServletRequestBuilder request = member(get("/member/events"));
        if (includeCancelled != null) {
            request.param("includeCancelled", String.valueOf(includeCancelled));
        }
        return objectMapper.readTree(mvc.perform(request)
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data/content");
    }

    private static List<String> titles(JsonNode content) {
        List<String> titles = new ArrayList<>();
        content.forEach(item -> titles.add(item.get("title").asText()));
        return titles;
    }

    private MockHttpServletRequestBuilder member(MockHttpServletRequestBuilder request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        return request.servletPath(path).header("X-API-KEY", "test-member-key")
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

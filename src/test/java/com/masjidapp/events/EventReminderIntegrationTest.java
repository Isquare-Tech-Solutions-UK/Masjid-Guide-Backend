package com.masjidapp.events;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Event;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.EventRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.tenant.EventReminderJob;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Members get one push about 12 hours before an event. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class EventReminderIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private EventRepository eventRepository;
    @Autowired private EventReminderService reminders;
    @Autowired private EventReminderJob job;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser admin;
    private String token;
    private LocalDateTime now;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Reminder");
        admin = support.createAdmin(masjid);
        token = adminToken();
        now = LocalDateTime.of(2031, 3, 7, 9, 0);
        when(s3Service.uploadEventImages(any())).thenReturn(List.of());
    }

    @Test
    void oneReminderAboutTwelveHoursBefore() throws Exception {
        String soon = create("Seerah talk", now.plusHours(10), "published", null);
        String later = create("Quran competition", now.plusHours(20), "published", null);
        create("Draft idea", now.plusHours(5), "draft", null);

        assertThat(sendDue(now)).isEqualTo(1);
        verify(fcmService).sendToTopic(eq("m-" + masjid.getId() + "-events"), eq("Seerah talk"),
                eq("Today at 7:00 pm · Main hall"),
                argThat(data -> "event_reminder".equals(data.get("type")) && soon.equals(data.get("id"))));

        // Not again, and the later one when its time comes.
        assertThat(sendDue(now.plusMinutes(5))).isZero();
        assertThat(sendDue(now.plusHours(9))).isEqualTo(1);
        verify(fcmService).sendToTopic(anyString(), eq("Quran competition"), eq("Tomorrow at 5:00 am · Main hall"), anyMap());
        assertThat(reminded(later)).isNotNull();
    }

    @Test
    void noPushForWebsiteOnlyEventsOrRightAfterANotification() throws Exception {
        String websiteOnly = create("Open day", now.plusHours(6), "published", "false");
        String notified = create("Iftar", now.plusHours(8), "published", null);
        clearInvocations(fcmService); // publishing sent a "New event" push
        TenantContext.runAs(masjid.getId(), () -> {
            Event e = eventRepository.findById(UUID.fromString(notified)).orElseThrow();
            e.setNotificationSentAt(now.minusHours(2));
            eventRepository.save(e);
        });

        assertThat(sendDue(now)).isZero();
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());
        assertThat(reminded(websiteOnly)).isNotNull();
        assertThat(reminded(notified)).isNotNull();
    }

    @Test
    void movingAnEventRemindsAgainForTheNewTime() throws Exception {
        String id = create("Fundraiser", now.plusHours(10), "published", null);
        assertThat(sendDue(now)).isEqualTo(1);
        clearInvocations(fcmService);

        mvc.perform(admin(multipart(HttpMethod.PUT, "/admin/events/" + id))
                        .param("date", now.plusDays(2).withHour(18).toString()))
                .andExpect(status().isOk());
        assertThat(reminded(id)).isNull();
        assertThat(sendDue(now.plusDays(2).withHour(7))).isEqualTo(1);
        verify(fcmService, times(1)).sendToTopic(anyString(), eq("Fundraiser"), eq("Today at 6:00 pm · Main hall"), anyMap());
    }

    @Test
    void theJobRunsForEveryMasjidWithoutFailing() {
        job.run();
    }

    private int sendDue(LocalDateTime at) {
        return TenantContext.runAs(masjid.getId(), () -> reminders.sendDue(at));
    }

    private LocalDateTime reminded(String id) {
        return TenantContext.runAs(masjid.getId(),
                () -> eventRepository.findById(UUID.fromString(id)).orElseThrow().getReminderSentAt());
    }

    private String create(String title, LocalDateTime date, String status, String showOnApp) throws Exception {
        var request = multipart("/admin/events");
        request.param("title", title).param("speaker", "Imam").param("description", "d")
                .param("venue", "Main hall").param("status", status).param("date", date.toString());
        if (showOnApp != null) {
            request.param("showOnApp", showOnApp);
        }
        String body = mvc.perform(admin(request)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/id").asText();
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

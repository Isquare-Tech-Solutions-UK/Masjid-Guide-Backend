package com.masjidapp.events;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Event;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.EventRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.tenant.EventSeriesJob;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** An admin creates a weekly event; every occurrence is an event of its own that can be changed alone or onwards. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RepeatingEventsIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private EventRepository eventRepository;
    @Autowired private EventSeriesJob job;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser admin;
    private String token;
    private LocalDate firstFriday;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Series");
        admin = support.createAdmin(masjid);
        token = adminToken();
        firstFriday = LocalDate.now().plusDays(1).with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
        when(s3Service.uploadEventImages(any())).thenReturn(List.of());
    }

    @Test
    void aWeeklyEventWithAnEndMakesEveryOccurrence() throws Exception {
        JsonNode created = createWeekly("Tafsir circle", 10, null);
        assertThat(created.at("/repeat/frequency").asText()).isEqualTo("weekly");
        assertThat(created.at("/repeat/days/0").asText()).isEqualTo("FRI");
        assertThat(created.at("/repeat/count").asInt()).isEqualTo(10);

        List<Event> all = occurrences(created);
        assertThat(all).hasSize(10);
        assertThat(all).extracting(Event::getDate).containsExactlyElementsOf(
                java.util.stream.IntStream.range(0, 10).mapToObj(i -> firstFriday.plusWeeks(i).atTime(19, 30)).toList());
        assertThat(all).allSatisfy(e -> assertThat(e.getEndDate()).isEqualTo(e.getDate().plusHours(1)));

        // Members see each occurrence as an upcoming event.
        JsonNode list = objectMapper.readTree(mvc.perform(member(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/member/events")).param("status", "upcoming").param("size", "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data/content");
        assertThat(list.size()).isEqualTo(10);
    }

    @Test
    void membersCanListARepeatingEventOnceByItsNextOccurrence() throws Exception {
        JsonNode created = createWeekly("Quran circle", 10, null);
        List<Event> all = occurrences(created);
        // The first one is called off, so the next one stands for the series.
        mvc.perform(admin(post("/admin/events/" + all.get(0).getId() + "/cancel"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"notifyMembers\":false}"))
                .andExpect(status().isOk());

        JsonNode list = objectMapper.readTree(mvc.perform(member(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/member/events")).param("collapseSeries", "true").param("size", "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
        assertThat(list.at("/content").size()).isEqualTo(1);
        assertThat(list.at("/content/0/id").asText()).isEqualTo(all.get(1).getId().toString());
        assertThat(list.at("/content/0/repeat/seriesId").asText()).isEqualTo(created.at("/repeat/seriesId").asText());
        assertThat(list.at("/pagination/totalElements").asInt()).isEqualTo(1);
    }

    @Test
    void adminsCanListAndCountARepeatingEventOnce() throws Exception {
        JsonNode created = createWeekly("Tafsir class", 10, null);
        List<Event> all = occurrences(created);
        mvc.perform(admin(post("/admin/events/" + all.get(0).getId() + "/cancel"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"notifyMembers\":false}"))
                .andExpect(status().isOk());

        JsonNode list = objectMapper.readTree(mvc.perform(admin(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/admin/events")).param("collapseSeries", "true").param("size", "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
        assertThat(list.at("/content").size()).isEqualTo(1);
        assertThat(list.at("/content/0/id").asText()).isEqualTo(all.get(1).getId().toString());

        // The cancelled filter still finds the one that was called off.
        JsonNode cancelled = objectMapper.readTree(mvc.perform(admin(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/admin/events")).param("collapseSeries", "true").param("status", "cancelled"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data/content");
        assertThat(cancelled.size()).isEqualTo(1);
        assertThat(cancelled.at("/0/id").asText()).isEqualTo(all.get(0).getId().toString());

        JsonNode counts = objectMapper.readTree(mvc.perform(admin(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/admin/events/counts")).param("collapseSeries", "true"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
        assertThat(counts.at("/all").asLong()).isEqualTo(1);
        assertThat(counts.at("/cancelled").asLong()).isEqualTo(1);

        // Without the flag, every occurrence is listed as before.
        JsonNode every = objectMapper.readTree(mvc.perform(admin(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/admin/events")).param("size", "50"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data/pagination/totalElements");
        assertThat(every.asInt()).isEqualTo(all.size());
    }

    @Test
    void anEndlessSeriesIsMadeSixMonthsAheadAndTheJobKeepsItThere() throws Exception {
        JsonNode created = createWeekly("Youth club", null, null);
        List<Event> made = occurrences(created);
        LocalDate horizon = LocalDate.now().plusDays(EventSeriesService.HORIZON_DAYS);
        assertThat(made.get(made.size() - 1).getDate().toLocalDate()).isAfter(horizon.minusDays(8));
        assertThat(made.get(made.size() - 1).getDate().toLocalDate()).isBeforeOrEqualTo(horizon.plusDays(7));

        // Nothing new today; a later day brings more.
        job.run();
        assertThat(occurrences(created)).hasSameSizeAs(made);
        UUID seriesId = UUID.fromString(created.at("/repeat/seriesId").asText());
        LocalDate later = LocalDate.now().plusDays(28);
        int more = TenantContext.runAs(masjid.getId(), () -> seriesService.extendAll(later));
        List<Event> extended = occurrences(created);
        assertThat(more).isPositive();
        assertThat(extended).hasSize(made.size() + more);
        assertThat(extended.get(extended.size() - 1).getDate().toLocalDate())
                .isAfter(later.plusDays(EventSeriesService.HORIZON_DAYS - 7));
        assertThat(extended.get(extended.size() - 1).getSeries().getId()).isEqualTo(seriesId);
    }

    @Autowired private EventSeriesService seriesService;

    @Test
    void changingOneOccurrenceOrThatAndEveryLaterOne() throws Exception {
        JsonNode created = createWeekly("Halaqa", 4, null);
        List<Event> all = occurrences(created);

        // Only the second one.
        mvc.perform(admin(multipart(HttpMethod.PUT, "/admin/events/" + all.get(1).getId()))
                        .param("venue", "Library"))
                .andExpect(status().isOk());
        // The third and every later one: new title and a new time on their own days.
        mvc.perform(admin(multipart(HttpMethod.PUT, "/admin/events/" + all.get(2).getId()))
                        .param("title", "Evening halaqa")
                        .param("date", firstFriday.plusWeeks(2).atTime(20, 0).toString())
                        .param("endDate", firstFriday.plusWeeks(2).atTime(21, 30).toString())
                        .param("applyToFollowing", "true"))
                .andExpect(status().isOk());

        List<Event> after = occurrences(created);
        assertThat(after).extracting(Event::getVenue).containsExactly("Main hall", "Library", "Main hall", "Main hall");
        assertThat(after).extracting(Event::getTitle).containsExactly("Halaqa", "Halaqa", "Evening halaqa", "Evening halaqa");
        assertThat(after.get(3).getDate()).isEqualTo(firstFriday.plusWeeks(3).atTime(20, 0));
        assertThat(after.get(3).getEndDate()).isEqualTo(firstFriday.plusWeeks(3).atTime(21, 30));
        assertThat(after.get(1).getDate()).isEqualTo(firstFriday.plusWeeks(1).atTime(19, 30));
    }

    @Test
    void replacingTheImageOfOneOccurrenceKeepsTheSharedFile() throws Exception {
        when(s3Service.uploadEventImages(any())).thenReturn(List.of("https://cdn/shared.jpg"));
        JsonNode created = createWeekly("Poster event", 3, new MockMultipartFile("images", "a.jpg", "image/jpeg", new byte[]{1}));
        List<Event> all = occurrences(created);
        assertThat(all).allSatisfy(e -> assertThat(e.getImages()).containsExactly("https://cdn/shared.jpg"));

        when(s3Service.uploadEventImages(any())).thenReturn(List.of("https://cdn/new.jpg"));
        mvc.perform(admin(multipart(HttpMethod.PUT, "/admin/events/" + all.get(0).getId())
                        .file(new MockMultipartFile("images", "b.jpg", "image/jpeg", new byte[]{2}))))
                .andExpect(status().isOk());
        verify(s3Service, never()).deleteEventImages(anyList());

        // Once every occurrence has moved on, the old file goes.
        mvc.perform(admin(multipart(HttpMethod.PUT, "/admin/events/" + all.get(1).getId())
                        .file(new MockMultipartFile("images", "b.jpg", "image/jpeg", new byte[]{2}))
                        .param("applyToFollowing", "true")))
                .andExpect(status().isOk());
        verify(s3Service).deleteEventImages(List.of("https://cdn/shared.jpg"));
    }

    @Test
    void deletingAnOccurrenceAndEveryLaterOneEndsTheSeries() throws Exception {
        JsonNode created = createWeekly("Short course", null, null);
        List<Event> all = occurrences(created);
        mvc.perform(admin(delete("/admin/events/" + all.get(2).getId())).param("andFollowing", "true"))
                .andExpect(status().isOk());

        assertThat(occurrences(created)).hasSize(2);
        int more = TenantContext.runAs(masjid.getId(), () -> seriesService.extendAll(LocalDate.now().plusDays(60)));
        assertThat(more).isZero();
    }

    @Test
    void aBadRuleIsRejectedBeforeAnythingIsSaved() throws Exception {
        mvc.perform(admin(multipart("/admin/events"))
                        .param("title", "Bad").param("speaker", "S").param("description", "d").param("venue", "v")
                        .param("date", firstFriday.atTime(19, 30).toString())
                        .param("repeat", "weekly").param("repeatDays", "MON"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value(
                        "The event is on a Friday but repeats on Monday. Include Friday or move the first date."));
        verify(s3Service, never()).uploadEventImages(any());
    }

    private JsonNode createWeekly(String title, Integer count, MockMultipartFile image) throws Exception {
        var request = multipart("/admin/events");
        if (image != null) {
            request.file(image);
        }
        request.param("title", title).param("speaker", "Imam").param("description", "Weekly")
                .param("venue", "Main hall").param("status", "published")
                .param("date", firstFriday.atTime(19, 30).toString())
                .param("endDate", firstFriday.atTime(20, 30).toString())
                .param("repeat", "weekly");
        if (count != null) {
            request.param("repeatCount", count.toString());
        }
        String body = mvc.perform(admin(request)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private List<Event> occurrences(JsonNode created) {
        UUID seriesId = UUID.fromString(created.at("/repeat/seriesId").asText());
        return TenantContext.runAs(masjid.getId(), () -> eventRepository.findBySeriesIdAndDateAfterOrderByDateAsc(
                seriesId, LocalDateTime.of(2000, 1, 1, 0, 0)));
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

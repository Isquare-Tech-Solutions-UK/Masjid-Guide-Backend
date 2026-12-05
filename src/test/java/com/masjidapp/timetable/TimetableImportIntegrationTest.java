package com.masjidapp.timetable;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.PrayerTime;
import com.masjidapp.repository.PrayerTimeRepository;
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
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** An admin downloads the template, checks a filled-in timetable and imports it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class TimetableImportIntegrationTest {

    private static final String BASE = "/admin/prayer-times/import";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private PrayerTimeRepository prayerTimeRepository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjid;
    private AdminUser admin;

    @BeforeEach
    void setUp() {
        masjid = support.createMasjid("Masjid Timetable");
        admin = support.createAdmin(masjid);
    }

    @Test
    void theTemplateIsACsvDownload() throws Exception {
        mvc.perform(admin(get(BASE + "/template")))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"prayer-timetable-template.csv\""))
                .andExpect(content().string(TimetableCsv.template()));
    }

    @Test
    void previewSaysWhatWouldChangeAndImportOverwritesPastAndFutureDays() throws Exception {
        LocalDate past = LocalDate.now().minusDays(30);
        LocalDate future = LocalDate.now().plusDays(30);
        TenantContext.runAs(masjid.getId(), () -> prayerTimeRepository.save(PrayerTime.builder()
                .date(past).hijriDate("old")
                .prayers(objectMapper.createObjectNode().put("old", true))
                .build()));

        String csv = String.join(",", TimetableCsv.COLUMNS) + "\n"
                + row(past) + row(future);

        mvc.perform(admin(upload(BASE + "/preview", csv)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ready").value(true))
                .andExpect(jsonPath("$.data.saved").value(false))
                .andExpect(jsonPath("$.data.rows").value(2))
                .andExpect(jsonPath("$.data.newDays").value(1))
                .andExpect(jsonPath("$.data.updatedDays").value(1))
                .andExpect(jsonPath("$.data.firstDate").value(past.toString()))
                .andExpect(jsonPath("$.data.lastDate").value(future.toString()));
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());

        mvc.perform(admin(upload(BASE, csv)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.saved").value(true))
                .andExpect(jsonPath("$.data.newDays").value(1))
                .andExpect(jsonPath("$.data.updatedDays").value(1));

        PrayerTime overwritten = TenantContext.runAs(masjid.getId(), () -> prayerTimeRepository.findByDate(past).orElseThrow());
        assertThat(overwritten.getHijriDate()).isNull();
        assertThat(overwritten.getPrayers().at("/isha/jamah").asText()).isEqualTo("19:00");
        assertThat(TenantContext.runAs(masjid.getId(), () -> prayerTimeRepository.existsByDate(future))).isTrue();
        verify(fcmService, times(1)).sendToTopic(
                eq("m-" + masjid.getId() + "-prayer-updates"), eq("Prayer Times Updated"), anyString(), any());

        // Another masjid sees none of it.
        Masjid other = support.createMasjid("Other Timetable");
        assertThat(TenantContext.runAs(other.getId(), () -> prayerTimeRepository.existsByDate(future))).isFalse();
    }

    @Test
    void aFileWithProblemsSavesNothing() throws Exception {
        LocalDate day = LocalDate.now().plusDays(3);
        String csv = String.join(",", TimetableCsv.COLUMNS) + "\n"
                + row(day)
                + "tomorrow,06:10,06:40,07:45,12:05,12:45,13:50,14:15,15:50,15:55,17:30,19:00,,,,,,,\n";

        mvc.perform(admin(upload(BASE, csv)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("TIMETABLE_INVALID"))
                .andExpect(jsonPath("$.error.message").value("1 problem in the file. Nothing was saved."))
                .andExpect(jsonPath("$.error.details.problems[0].row").value(3));

        assertThat(TenantContext.runAs(masjid.getId(), () -> prayerTimeRepository.existsByDate(day))).isFalse();
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    void skipInvalidSavesTheGoodRowsAndListsTheRest() throws Exception {
        LocalDate day = LocalDate.now().plusDays(4);
        String csv = String.join(",", TimetableCsv.COLUMNS) + "\n"
                + row(day)
                + "tomorrow,06:10,06:40,07:45,12:05,12:45,13:50,14:15,15:50,15:55,17:30,19:00,,,,,,,\n";

        mvc.perform(admin(upload(BASE + "?skipInvalid=true", csv)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.saved").value(true))
                .andExpect(jsonPath("$.data.ready").value(false))
                .andExpect(jsonPath("$.data.newDays").value(1))
                .andExpect(jsonPath("$.data.problems[0].row").value(3));

        PrayerTime saved = TenantContext.runAs(masjid.getId(), () -> prayerTimeRepository.findByDate(day).orElseThrow());
        assertThat(saved.getUpdatedByName()).isEqualTo(admin.getFullName());
        verify(fcmService, times(1)).sendToTopic(anyString(), anyString(), anyString(), any());
    }

    private static String row(LocalDate date) {
        return date + ",06:10,06:40,07:45,12:05,12:45,13:50,14:15,15:50,15:55,17:30,19:00,,,,,,,\n";
    }

    private static MockHttpServletRequestBuilder upload(String path, String csv) {
        return multipart(path).file(new MockMultipartFile("file", "timetable.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8)));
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

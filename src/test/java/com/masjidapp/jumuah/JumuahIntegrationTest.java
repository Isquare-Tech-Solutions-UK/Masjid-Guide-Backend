package com.masjidapp.jumuah;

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

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Standing Jumu'ah times fill in Fridays that have none, and today's times say when the next Jumu'ah is. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class JumuahIntegrationTest {

    private static final String PRAYERS = "{\"fajr\":{\"athan\":\"06:15\",\"jamah\":\"06:45\"},"
            + "\"zuhr\":{\"athan\":\"12:05\",\"jamah\":\"12:45\"},\"asr\":{\"athan\":\"14:00\",\"jamah\":\"14:15\"},"
            + "\"maghrib\":{\"athan\":\"15:55\",\"jamah\":\"16:00\"},\"isha\":{\"athan\":\"17:30\",\"jamah\":\"19:00\"}}";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjid;
    private AdminUser admin;
    private String token;
    private LocalDate today;
    private LocalDate friday;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Jumuah");
        admin = support.createAdmin(masjid);
        token = adminToken();
        today = LocalDate.now();
        friday = today.with(TemporalAdjusters.nextOrSame(DayOfWeek.FRIDAY));
    }

    @Test
    void standingTimesAreTidiedAndFillInAFridayWithoutItsOwn() throws Exception {
        mvc.perform(admin(put("/admin/settings/jumuah")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slots\":[{\"jamah\":\"14:00\",\"label\":\"Arabic\"},{\"khutbah\":\"12:45\",\"jamah\":\"13:15\",\"label\":\"English\"}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.slots[0].jamah").value("13:15"))
                .andExpect(jsonPath("$.data.slots[1].label").value("Arabic"));
        mvc.perform(admin(get("/admin/settings/jumuah")))
                .andExpect(jsonPath("$.data.slots.length()").value(2));

        createDay(today, null);
        if (!friday.equals(today)) {
            createDay(friday, null);
        }

        // That Friday shows the standing times, and today says the next Jumu'ah uses them.
        mvc.perform(member(get("/member/prayer-times/date")).param("date", friday.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.jumuahTimes[1].jamah").value("14:00"));
        mvc.perform(member(get("/member/prayer-times/today")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nextJumuah.date").value(friday.toString()))
                .andExpect(jsonPath("$.data.nextJumuah.source").value("standing"))
                .andExpect(jsonPath("$.data.nextJumuah.slots[0].label").value("English"));
    }

    @Test
    void aFridaysOwnTimesWinAndOtherDaysCannotHaveAny() throws Exception {
        mvc.perform(admin(put("/admin/settings/jumuah")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"slots\":[{\"jamah\":\"13:30\"}]}"))
                .andExpect(status().isOk());
        createDay(friday, "[{\"khutbah\":\"12:30\",\"jamah\":\"13:00\"},{\"jamah\":\"14:15\",\"label\":\"Overflow hall\"}]");
        if (!friday.equals(today)) {
            createDay(today, null);
        }
        mvc.perform(member(get("/member/prayer-times/today")))
                .andExpect(jsonPath("$.data.nextJumuah.source").value("timetable"))
                .andExpect(jsonPath("$.data.nextJumuah.slots.length()").value(2))
                .andExpect(jsonPath("$.data.nextJumuah.slots[1].label").value("Overflow hall"));

        LocalDate saturday = friday.plusDays(1);
        mvc.perform(admin(post("/admin/prayer-times")).contentType(MediaType.APPLICATION_JSON)
                        .content(day(saturday, "[{\"jamah\":\"13:00\"}]")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.message").value(
                        "Jumu'ah times are only for Fridays; " + saturday + " is a Saturday"));
    }

    private void createDay(LocalDate date, String jumuah) throws Exception {
        mvc.perform(admin(post("/admin/prayer-times")).contentType(MediaType.APPLICATION_JSON).content(day(date, jumuah)))
                .andExpect(status().isCreated());
    }

    private static String day(LocalDate date, String jumuah) {
        return "{\"date\":\"" + date + "\",\"prayers\":" + PRAYERS
                + (jumuah == null ? "" : ",\"jumuahTimes\":" + jumuah) + "}";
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

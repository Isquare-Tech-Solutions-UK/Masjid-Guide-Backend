package com.masjidapp.prayer;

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

import java.time.LocalDate;
import java.util.Map;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Editing one day records who did it, and tells people only when asked to. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PrayerTimeUpdateIntegrationTest {

    private static final String BASE = "/admin/prayer-times";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjid;
    private AdminUser admin;

    @BeforeEach
    void setUp() {
        masjid = support.createMasjid("Masjid Edit Day");
        admin = support.createAdmin(masjid);
    }

    @Test
    void editingADayNamesTheAdminAndNotifiesOnlyWhenTicked() throws Exception {
        String token = adminToken();
        String today = LocalDate.now().toString();
        String created = mvc.perform(admin(post(BASE), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"date\":\"" + today + "\",\"prayers\":" + prayers("16:30") + "}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.updatedByName").value(admin.getFullName()))
                .andReturn().getResponse().getContentAsString();
        String id = objectMapper.readTree(created).at("/data/id").asText();
        String topic = "m-" + masjid.getId() + "-prayer-updates";
        clearInvocations(fcmService);

        mvc.perform(admin(put(BASE + "/" + id), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prayers\":" + prayers("16:45") + ",\"notifyMembers\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.prayers.asr.jamah").value("16:45"))
                .andExpect(jsonPath("$.data.updatedByName").value(admin.getFullName()));
        verify(fcmService).sendToTopic(eq(topic), eq("Prayer time change"),
                eq("Asr Jama'ah today is now 16:45."), any());
        verify(fcmService, never()).sendDataToTopic(anyString(), anyMap());
        clearInvocations(fcmService);

        mvc.perform(admin(put(BASE + "/" + id), token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"prayers\":" + prayers("17:00") + "}"))
                .andExpect(status().isOk());
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), any());
        verify(fcmService).sendDataToTopic(eq(topic), argThat((Map<String, String> d) ->
                "true".equals(d.get("isUpdate")) && today.equals(d.get("fromDate"))));
    }

    private static String prayers(String asrJamaah) {
        return "{\"fajr\":{\"athan\":\"06:05\",\"jamah\":\"06:30\"},\"sunrise\":{\"athan\":\"07:49\"},"
                + "\"zuhr\":{\"athan\":\"11:56\",\"jamah\":\"13:00\"},\"asr\":{\"athan\":\"13:41\",\"jamah\":\"" + asrJamaah + "\"},"
                + "\"maghrib\":{\"athan\":\"15:53\",\"jamah\":\"15:58\"},\"isha\":{\"athan\":\"17:40\",\"jamah\":\"19:30\"}}";
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request, String token) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        return request.servletPath(path)
                .header("Authorization", "Bearer " + token)
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
    }

    private String adminToken() throws Exception {
        String body = mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        return json.at("/data/accessToken").asText();
    }
}

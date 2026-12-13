package com.masjidapp.demo.live;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The shared live demo: a sample masjid that resets, with a login that can't lock others out. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.demo.live.enabled=true", "app.demo.live.slug=demo-test", "app.demo.live.email=demo-test@masjidguide.com",
        "app.demo.live.password=DemoPass123!"})
class LiveDemoIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private LiveDemoService service;
    @Autowired private MasjidRepository masjidRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    @Test
    void resetPutsTheSampleBackAndLeavesOtherMasjidsAlone() {
        Masjid other = support.createMasjid("Masjid Next Door");
        int otherBefore = count(other.getId(), "masjid_settings");

        service.reset();
        UUID demo = TenantContext.runAsRoot(() -> masjidRepository.findBySlug("demo-test").orElseThrow().getId());
        assertThat(count(demo, "announcements")).isEqualTo(3);
        assertThat(count(demo, "events")).isEqualTo(3);
        assertThat(count(demo, "campaigns")).isEqualTo(3);
        assertThat(count(demo, "prayer_times")).isEqualTo(68);

        TenantContext.runAs(demo, () -> jdbc.update(
                "INSERT INTO announcements (masjid_id, title, message, status) VALUES (?, 'Visitor', 'Hi', 'draft'::announcement_status)", demo));
        assertThat(count(demo, "announcements")).isEqualTo(4);

        service.reset();
        assertThat(count(demo, "announcements")).isEqualTo(3);
        assertThat(count(demo, "prayer_times")).isEqualTo(68);
        assertThat(count(other.getId(), "masjid_settings")).isEqualTo(otherBefore);
        assertThat(service.nextReset()).isAfter(Instant.now());
    }

    @Test
    void theDemoLoginCanEditContentButNotItselfOrStripe() throws Exception {
        service.reset();
        String token = login();

        mvc.perform(put("/admin/account/password").servletPath("/admin/account/password").header("Authorization", "Bearer " + token)
                        .header(TenantResolutionFilter.HEADER, "demo-test").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"DemoPass123!\",\"newPassword\":\"Hijacked123!\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("DEMO_LOCKED"));
        mvc.perform(post("/admin/account/admins").servletPath("/admin/account/admins").header("Authorization", "Bearer " + token)
                        .header(TenantResolutionFilter.HEADER, "demo-test").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"X\",\"email\":\"x@example.com\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/admin/settings/stripe/connect").servletPath("/admin/settings/stripe/connect").header("Authorization", "Bearer " + token)
                        .header(TenantResolutionFilter.HEADER, "demo-test").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/admin/account").servletPath("/admin/account").header("Authorization", "Bearer " + token)
                        .header(TenantResolutionFilter.HEADER, "demo-test"))
                .andExpect(status().isOk());

        login(); // the password still works

        mvc.perform(post("/admin/auth/forgot-password").servletPath("/admin/auth/forgot-password")
                        .header(TenantResolutionFilter.HEADER, "demo-test").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"demo-test@masjidguide.com\"}"))
                .andExpect(status().isOk());
        verify(emailService, never()).send(anyString(), anyString(), anyString());
        verify(emailService, never()).send(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void theProductSiteGetsTheLoginAndNextReset() throws Exception {
        mvc.perform(get("/public/demo/live").servletPath("/public/demo/live"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.email").value("demo-test@masjidguide.com"))
                .andExpect(jsonPath("$.data.password").value("DemoPass123!"))
                .andExpect(jsonPath("$.data.resetHours").value(2))
                .andExpect(jsonPath("$.data.nextResetAt").exists());
    }

    private String login() throws Exception {
        String body = mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, "demo-test").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"demo-test@masjidguide.com\",\"password\":\"DemoPass123!\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/accessToken").asText();
    }

    private int count(UUID masjidId, String table) {
        return TenantContext.runAsRoot(() -> jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE masjid_id = ?", Integer.class, masjidId));
    }
}

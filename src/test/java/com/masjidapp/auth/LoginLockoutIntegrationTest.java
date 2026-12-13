package com.masjidapp.auth;

import com.jayway.jsonpath.JsonPath;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.service.FcmService;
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

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sign-in pauses for 15 minutes after five wrong passwords, and reset links
 * can be checked before the admin types a new password.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LoginLockoutIntegrationTest {

    private static final String CONSOLE_HOST = "admin.masjidguide.com";

    @Autowired private MockMvc mvc;
    @Autowired private TenantTestSupport support;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private AdminUser admin;

    @BeforeEach
    void setUp() {
        Masjid masjid = support.createMasjid("Masjid Lock");
        admin = support.createAdmin(masjid);
    }

    @Test
    void wrongPasswordsCountDownThenPauseSignIn() throws Exception {
        for (int left = 4; left >= 1; left--) {
            mvc.perform(login(admin.getEmail(), "wrong-password"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.code").value("INVALID_CREDENTIALS"))
                    .andExpect(jsonPath("$.error.details.attemptsLeft").value(left));
        }
        String body = mvc.perform(login(admin.getEmail(), "wrong-password"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_LOCKED"))
                .andReturn().getResponse().getContentAsString();
        Instant until = Instant.parse(JsonPath.read(body, "$.error.details.lockedUntil"));
        assertThat(Duration.between(Instant.now(), until)).isBetween(Duration.ofMinutes(14), Duration.ofMinutes(16));

        // The right password does not get in while paused.
        mvc.perform(login(admin.getEmail(), TenantTestSupport.PASSWORD))
                .andExpect(status().isLocked());
    }

    @Test
    void aSuccessfulSignInResetsTheCount() throws Exception {
        mvc.perform(login(admin.getEmail(), "wrong-password"))
                .andExpect(jsonPath("$.error.details.attemptsLeft").value(4));
        mvc.perform(login(admin.getEmail(), TenantTestSupport.PASSWORD)).andExpect(status().isOk());
        mvc.perform(login(admin.getEmail(), "wrong-password"))
                .andExpect(jsonPath("$.error.details.attemptsLeft").value(4));
    }

    @Test
    void anUnknownEmailGetsTheSameAnswers() throws Exception {
        String email = "nobody-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        for (int left = 4; left >= 1; left--) {
            mvc.perform(login(email, "wrong-password"))
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.error.details.attemptsLeft").value(left));
        }
        mvc.perform(login(email, "wrong-password"))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.error.code").value("ACCOUNT_LOCKED"));
    }

    @Test
    void aResetLinkCanBeCheckedAndExpiresOnceANewOneIsSent() throws Exception {
        String first = requestResetToken(1);
        mvc.perform(check(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(admin.getEmail()))
                .andExpect(jsonPath("$.data.purpose").value("reset"))
                .andExpect(jsonPath("$.data.expired").value(false));

        requestResetToken(2);
        mvc.perform(check(first))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.expired").value(true))
                .andExpect(jsonPath("$.data.status").value("replaced"));

        // MG-231: an unknown link has its own state.
        mvc.perform(check("not-a-real-token"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("LINK_INVALID"));
    }

    private String requestResetToken(int times) throws Exception {
        mvc.perform(onConsole(post("/admin/auth/forgot-password"), "/admin/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\"}"))
                .andExpect(status().isOk());
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(emailService, org.mockito.Mockito.times(times)).send(eq(admin.getEmail()), anyString(), text.capture(), anyString());
        String latest = text.getAllValues().get(text.getAllValues().size() - 1);
        assertThat(latest).contains("30 minutes");
        Matcher m = Pattern.compile("token=([A-Za-z0-9_-]+)").matcher(latest);
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private MockHttpServletRequestBuilder check(String token) {
        return onConsole(post("/admin/auth/reset-password/check"), "/admin/auth/reset-password/check")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\"}");
    }

    private MockHttpServletRequestBuilder login(String email, String password) {
        return onConsole(post("/admin/auth/login"), "/admin/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private static MockHttpServletRequestBuilder onConsole(MockHttpServletRequestBuilder builder, String path) {
        return builder.servletPath(path).with(r -> {
            r.setServerName(CONSOLE_HOST);
            return r;
        });
    }
}

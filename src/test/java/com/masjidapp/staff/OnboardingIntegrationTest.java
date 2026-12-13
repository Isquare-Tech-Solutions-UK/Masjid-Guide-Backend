package com.masjidapp.staff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Staff onboard a masjid; its admin sets a password from the invitation and signs in. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OnboardingIntegrationTest {

    private static final Pattern TOKEN = Pattern.compile("reset-password\\?token=([A-Za-z0-9_-]+)");

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private AdminUserRepository adminUserRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private String staffEmail;

    @BeforeEach
    void setUp() {
        staffEmail = "staff-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        adminUserRepository.save(AdminUser.builder()
                .email(staffEmail)
                .username(staffEmail)
                .fullName("Staff")
                .passwordHash(passwordEncoder.encode(TenantTestSupport.PASSWORD))
                .platformStaff(true)
                .build());
        clearInvocations(emailService);
    }

    @Test
    void staffOnboardAMasjidAndItsAdminSignsIn() throws Exception {
        String slug = newSlug();
        String adminEmail = "first-" + slug + "@example.com";

        mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"slug":"%s","name":"Masjid Test","adminEmail":"%s","adminFullName":"First Admin"}
                                """.formatted(slug, adminEmail)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.masjid.slug").value(slug))
                .andExpect(jsonPath("$.data.adminCreated").value(true));

        // The new masjid answers on its own, with its settings and donation causes.
        mvc.perform(member("/member/masjid", slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Masjid Test"));
        mvc.perform(member("/member/donation-cause", slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.cause.length()").value(4));

        // The admin cannot sign in before choosing a password ...
        mvc.perform(login(adminEmail, TenantTestSupport.PASSWORD, slug)).andExpect(status().isUnauthorized());

        // ... and chooses one from the invitation.
        ArgumentCaptor<String> invite = ArgumentCaptor.forClass(String.class);
        verify(emailService).send(eq(adminEmail), anyString(), invite.capture(), anyString());
        assertThat(invite.getValue()).contains("https://admin.masjidguide.com/reset-password?token=");
        String token = tokenFromEmailTo(adminEmail);
        mvc.perform(resetPassword(token, "NewPassword1!", slug)).andExpect(status().isOk());
        mvc.perform(login(adminEmail, "NewPassword1!", slug)).andExpect(status().isOk());

        // The link works once (MG-228: and says so).
        mvc.perform(resetPassword(token, "Another1!", slug)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("LINK_USED"));
    }

    @Test
    void slugMustBeFreeAndNotReserved() throws Exception {
        String slug = newSlug();
        String body = """
                {"slug":"%s","name":"One","adminEmail":"a-%s@example.com","adminFullName":"A"}
                """;
        mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(slug, slug)))
                .andExpect(status().isCreated());
        mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted(slug, slug + "x")))
                .andExpect(status().isConflict());
        mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("www", "w")))
                .andExpect(status().isBadRequest());
        mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON).content(body.formatted("Bad_Slug", "b")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void suspendedMasjidIsRefused() throws Exception {
        Masjid masjid = support.createMasjid("To suspend");

        mvc.perform(staff(post("/staff/masjids/" + masjid.getId() + "/status"),
                        "/staff/masjids/" + masjid.getId() + "/status")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"suspended\"}"))
                .andExpect(status().isOk());

        mvc.perform(member("/member/masjid", masjid.getSlug()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("MASJID_SUSPENDED"));
    }

    @Test
    void staffAreaNeedsAStaffToken() throws Exception {
        Masjid masjid = support.createMasjid("Masjid A");
        AdminUser admin = support.createAdmin(masjid);
        String adminToken = accessToken(login(admin.getEmail(), TenantTestSupport.PASSWORD, masjid.getSlug()));

        mvc.perform(withPath(get("/staff/masjids"), "/staff/masjids")
                        .header("Authorization", "Bearer " + adminToken))
                .andExpect(status().isForbidden());

        // A masjid admin cannot use the staff login.
        mvc.perform(staffLogin(admin.getEmail())).andExpect(status().isUnauthorized());
    }

    @Test
    void staffTokenCannotOpenAMasjidsAdminPages() throws Exception {
        Masjid masjid = support.createMasjid("Masjid A");

        mvc.perform(staff(get("/admin/settings"), "/admin/settings")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("STAFF_TOKEN_NOT_FOR_MASJID"));
    }

    @Test
    void forgotPasswordOnlyEmailsAdminsOfThisMasjid() throws Exception {
        Masjid masjidA = support.createMasjid("Masjid A");
        Masjid masjidB = support.createMasjid("Masjid B");
        AdminUser adminA = support.createAdmin(masjidA);

        mvc.perform(forgot("nobody@example.com", masjidA.getSlug())).andExpect(status().isOk());
        mvc.perform(forgot(adminA.getEmail(), masjidB.getSlug())).andExpect(status().isOk());
        verify(emailService, never()).send(anyString(), anyString(), anyString());
        verify(emailService, never()).send(anyString(), anyString(), anyString(), anyString());

        mvc.perform(forgot(adminA.getEmail(), masjidA.getSlug())).andExpect(status().isOk());
        String token = tokenFromEmailTo(adminA.getEmail());

        mvc.perform(resetPassword(token, "Changed123!", masjidA.getSlug())).andExpect(status().isOk());
        mvc.perform(login(adminA.getEmail(), "Changed123!", masjidA.getSlug())).andExpect(status().isOk());
        mvc.perform(login(adminA.getEmail(), TenantTestSupport.PASSWORD, masjidA.getSlug()))
                .andExpect(status().isUnauthorized());
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private String tokenFromEmailTo(String email) {
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(emailService).send(eq(email), anyString(), body.capture(), anyString());
        Matcher matcher = TOKEN.matcher(body.getValue());
        assertThat(matcher.find()).as("email holds a reset link").isTrue();
        return matcher.group(1);
    }

    private MockHttpServletRequestBuilder staff(MockHttpServletRequestBuilder builder, String path) throws Exception {
        return withPath(builder, path).header("Authorization", "Bearer " + accessToken(staffLogin(staffEmail)));
    }

    private MockHttpServletRequestBuilder staffLogin(String email) {
        return withPath(post("/staff/auth/login"), "/staff/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}");
    }

    private MockHttpServletRequestBuilder login(String email, String password, String slug) {
        return withPath(post("/admin/auth/login"), "/admin/auth/login")
                .header(TenantResolutionFilter.HEADER, slug)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}");
    }

    private MockHttpServletRequestBuilder forgot(String email, String slug) {
        return withPath(post("/admin/auth/forgot-password"), "/admin/auth/forgot-password")
                .header(TenantResolutionFilter.HEADER, slug)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + email + "\"}");
    }

    private MockHttpServletRequestBuilder resetPassword(String token, String password, String slug) {
        return withPath(post("/admin/auth/reset-password"), "/admin/auth/reset-password")
                .header(TenantResolutionFilter.HEADER, slug)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"token\":\"" + token + "\",\"newPassword\":\"" + password + "\"}");
    }

    private String accessToken(MockHttpServletRequestBuilder loginRequest) throws Exception {
        String body = mvc.perform(loginRequest).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        return json.at("/data/accessToken").asText();
    }

    private static MockHttpServletRequestBuilder member(String path, String slug) {
        return withPath(get(path), path).header("X-API-KEY", "test-member-key")
                .header(TenantResolutionFilter.HEADER, slug);
    }

    private static MockHttpServletRequestBuilder withPath(MockHttpServletRequestBuilder builder, String path) {
        return builder.servletPath(path);
    }

    private static String newSlug() {
        return "o" + UUID.randomUUID().toString().substring(0, 8);
    }
}

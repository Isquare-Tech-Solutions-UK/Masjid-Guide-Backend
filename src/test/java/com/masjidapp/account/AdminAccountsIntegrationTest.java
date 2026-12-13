package com.masjidapp.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidRole;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.PasswordResetTokenRepository;
import com.masjidapp.security.ResetRequestLimiter;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import jakarta.servlet.http.Cookie;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * MG-227: invitations and their links, an existing login added to a second
 * masjid and switching between masjids, forgot-password limits, password and
 * email changes, and our team managing admins from MG Console.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminAccountsIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private AdminUserRepository adminUserRepository;
    @Autowired private PasswordResetTokenRepository tokenRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ResetRequestLimiter limiter;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser owner;
    private String token;
    private String refreshToken;

    @BeforeEach
    void setUp() throws Exception {
        limiter.clear();
        masjid = support.createMasjid("Masjid Accounts");
        owner = support.createAdmin(masjid);
        MvcResult login = login(masjid, owner.getEmail(), TenantTestSupport.PASSWORD);
        token = json(login).at("/data/accessToken").asText();
        refreshToken = login.getResponse().getCookie("refreshToken").getValue();
        clearInvocations(emailService);
    }

    // ── MG-228 · invitation links ──

    @Test
    void inviteLinkStatesAndAResetNeverCancelsAnInvite() throws Exception {
        String email = email("inv");
        invite("Aisha Khan", email);
        String invite = linkSentTo(email, "reset-password");

        check(invite).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ready"))
                .andExpect(jsonPath("$.data.purpose").value("invite"));

        // Asking for a reset link doesn't use up the invite.
        clearInvocations(emailService);
        forgot(email).andExpect(status().isOk());
        String reset = linkSentTo(email, "reset-password");
        check(invite).andExpect(jsonPath("$.data.status").value("ready"));
        check(reset).andExpect(jsonPath("$.data.purpose").value("reset"));
        assertThat(statusOf(email)).isEqualTo("invited");

        // The password rule is checked on the server too.
        choose(invite, "abcdefghij").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.newPassword").exists());
        choose(invite, "Bismillah786").andExpect(status().isOk());

        check(invite).andExpect(jsonPath("$.data.status").value("used"));
        choose(invite, "Another786").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("LINK_USED"));
        check("not-a-real-token").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("LINK_INVALID"));
        assertThat(statusOf(email)).isEqualTo("active");
        login(masjid, email, "Bismillah786");
    }

    @Test
    void resendReplacesTheOldLinkAndCancellingMakesItInvalid() throws Exception {
        String email = email("re");
        JsonNode invited = invite("Bilal Shah", email);
        String first = linkSentTo(email, "reset-password");
        String id = adminId(invited, email);

        clearInvocations(emailService);
        data(post("/admin/account/admins/" + id + "/resend"));
        String second = linkSentTo(email, "reset-password");
        check(first).andExpect(jsonPath("$.data.status").value("replaced"));
        check(second).andExpect(jsonPath("$.data.status").value("ready"));
        choose(first, "Bismillah786").andExpect(jsonPath("$.error.code").value("LINK_USED"));

        data(delete("/admin/account/admins/" + id));
        check(second).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("LINK_INVALID"));
    }

    @Test
    void anExpiredInviteCanBeRenewedFromItsLink() throws Exception {
        String email = email("exp");
        invite("Hamza Ali", email);
        String link = linkSentTo(email, "reset-password");

        renew(link).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("LINK_INVALID"));

        var stored = tokenRepository.findByTokenHash(sha256(link)).orElseThrow();
        stored.setExpiresAt(LocalDateTime.now().minusMinutes(1));
        tokenRepository.save(stored);
        check(link).andExpect(jsonPath("$.data.status").value("expired"));
        assertThat(statusOf(email)).isEqualTo("expired");

        clearInvocations(emailService);
        renew(link).andExpect(status().isOk()).andExpect(jsonPath("$.data.email").value(email));
        String fresh = linkSentTo(email, "reset-password");
        check(fresh).andExpect(jsonPath("$.data.status").value("ready")).andExpect(jsonPath("$.data.purpose").value("invite"));
        check(link).andExpect(jsonPath("$.data.status").value("replaced"));
        renew(link).andExpect(status().isBadRequest());
        assertThat(statusOf(email)).isEqualTo("invited");
    }

    // ── MG-230 · an existing login added to another masjid ──

    @Test
    void anExistingLoginIsAddedAndCanSwitchMasjids() throws Exception {
        Masjid other = support.createMasjid("Masjid Second");
        AdminUser sara = support.createAdmin(other);
        MvcResult saraLogin = login(other, sara.getEmail(), TenantTestSupport.PASSWORD);
        String saraToken = json(saraLogin).at("/data/accessToken").asText();
        String saraRefresh = saraLogin.getResponse().getCookie("refreshToken").getValue();
        clearInvocations(emailService);

        JsonNode added = data(post("/admin/account/admins").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Someone Else\",\"email\":\"" + sara.getEmail().toUpperCase() + "\"}"));
        assertThat(added.at("/invited/existingLogin").asBoolean()).isTrue();
        assertThat(added.at("/invited/fullName").asText()).isEqualTo("Test Admin");
        assertThat(statusOf(sara.getEmail())).isEqualTo("active");
        ArgumentCaptor<String> subject = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(emailService).send(eq(sara.getEmail()), subject.capture(), text.capture(), anyString());
        assertThat(subject.getValue()).isEqualTo("You can now manage Masjid Accounts on Masjid Guide");
        assertThat(text.getValue()).doesNotContain("token=");

        // Her session is for the other masjid; she sees both and switches.
        JsonNode mine = objectMapper.readTree(mvc.perform(as(saraToken, other, get("/admin/account/masjids")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
        assertThat(mine).hasSize(2);
        assertThat(names(mine)).containsExactly("Masjid Accounts", "Masjid Second");
        assertThat(mine.get(1).at("/current").asBoolean()).isTrue();

        MvcResult switched = mvc.perform(as(saraToken, other, post("/admin/auth/switch-masjid"))
                        .cookie(new Cookie("refreshToken", saraRefresh))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"masjidId\":\"" + masjid.getId() + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.masjid.id").value(masjid.getId().toString()))
                .andExpect(jsonPath("$.data.user.masjidRole").value("admin"))
                .andReturn();
        String newToken = json(switched).at("/data/accessToken").asText();
        String newRefresh = switched.getResponse().getCookie("refreshToken").getValue();
        mvc.perform(as(newToken, masjid, get("/admin/account"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.me.role").value("admin"));
        assertThat(refresh(masjid, newRefresh)).isEqualTo(200);
        assertThat(refresh(other, saraRefresh)).isNotEqualTo(200);

        // Not a masjid of hers.
        Masjid stranger = support.createMasjid("Masjid Stranger");
        mvc.perform(as(newToken, masjid, post("/admin/auth/switch-masjid"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"masjidId\":\"" + stranger.getId() + "\"}"))
                .andExpect(status().isNotFound());

        // She has a login, so there's no invite to resend.
        mvc.perform(admin(post("/admin/account/admins/" + sara.getId() + "/resend")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.id").exists());
    }

    // ── MG-231 · forgot password ──

    @Test
    void forgotPasswordSendsAFewEmailsThenGoesQuiet() throws Exception {
        for (int i = 0; i < 5; i++) {
            forgot(owner.getEmail()).andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.message").value("If that email belongs to an admin, a reset link is on its way."));
        }
        verify(emailService, times(3)).send(eq(owner.getEmail()), anyString(), anyString(), anyString());
        // Unknown emails get the same answer.
        forgot(email("nobody")).andExpect(status().isOk());
    }

    // ── MG-232 · password changes ──

    @Test
    void aFirstPasswordIsntReportedButAChangeIs() throws Exception {
        AdminUser temp = support.createAdmin(masjid);
        temp.setMustChangePassword(true);
        temp.setTempPasswordExpiresAt(LocalDateTime.now().plusDays(7));
        adminUserRepository.save(temp);
        String tempToken = json(login(masjid, temp.getEmail(), TenantTestSupport.PASSWORD)).at("/data/accessToken").asText();
        clearInvocations(emailService);

        mvc.perform(as(tempToken, masjid, put("/admin/account/password")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + TenantTestSupport.PASSWORD + "\",\"newPassword\":\"Bismillah786\"}"))
                .andExpect(status().isOk());
        verify(emailService, never()).send(eq(temp.getEmail()), anyString(), anyString(), anyString());

        mvc.perform(as(tempToken, masjid, put("/admin/account/password")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"Bismillah786\",\"newPassword\":\"Alhamdulillah99\"}"))
                .andExpect(status().isOk());
        verify(emailService).send(eq(temp.getEmail()), eq("Your Masjid Guide password was changed"), anyString(), anyString());
    }

    @Test
    void theOlderChangePasswordPathHasTheSameRulesAndEmail() throws Exception {
        mvc.perform(admin(put("/admin/auth/change-password")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + TenantTestSupport.PASSWORD + "\",\"newPassword\":\"abcdefghij\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.newPassword").exists());
        mvc.perform(admin(put("/admin/auth/change-password")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + TenantTestSupport.PASSWORD + "\",\"newPassword\":\"Bismillah786\"}"))
                .andExpect(status().isOk());
        verify(emailService).send(eq(owner.getEmail()), eq("Your Masjid Guide password was changed"), anyString(), anyString());
        assertThat(refresh(masjid, refreshToken)).isNotEqualTo(200);
    }

    // ── MG-233 · email changes ──

    @Test
    void aPendingEmailCanBeResentCancelledAndItsLinkHasClearStates() throws Exception {
        String newEmail = email("new");
        JsonNode saved = data(put("/admin/account/details").contentType(MediaType.APPLICATION_JSON)
                .content(details(newEmail)));
        assertThat(saved.at("/me/pendingEmail").asText()).isEqualTo(newEmail);
        assertThat(saved.at("/me/pendingEmailExpiresAt").isNull()).isFalse();
        String first = linkSentTo(newEmail, "confirm-email");

        // Saving the form again with the same pending email doesn't send another link.
        clearInvocations(emailService);
        data(put("/admin/account/details").contentType(MediaType.APPLICATION_JSON).content(details(newEmail)));
        verify(emailService, never()).send(eq(newEmail), anyString(), anyString(), anyString());

        data(post("/admin/account/email/resend"));
        String second = linkSentTo(newEmail, "confirm-email");
        confirm(first).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("LINK_INVALID"));

        JsonNode cancelled = data(delete("/admin/account/email/pending"));
        assertThat(cancelled.at("/me/pendingEmail").isNull()).isTrue();
        confirm(second).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("LINK_INVALID"));
        mvc.perform(admin(post("/admin/account/email/resend"))).andExpect(status().isBadRequest());

        // An old link says so.
        clearInvocations(emailService);
        data(put("/admin/account/details").contentType(MediaType.APPLICATION_JSON).content(details(newEmail)));
        String third = linkSentTo(newEmail, "confirm-email");
        AdminUser me = adminUserRepository.findById(owner.getId()).orElseThrow();
        me.setPendingEmailExpiresAt(LocalDateTime.now().minusMinutes(1));
        adminUserRepository.save(me);
        confirm(third).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.error.code").value("TOKEN_EXPIRED"));

        // A fresh link confirms once; opening it again says it's done.
        clearInvocations(emailService);
        data(put("/admin/account/details").contentType(MediaType.APPLICATION_JSON).content(details(newEmail)));
        String fourth = linkSentTo(newEmail, "confirm-email");
        confirm(fourth).andExpect(status().isOk());
        verify(emailService).send(eq(owner.getEmail()), eq("Your Masjid Guide email has changed"), anyString(), anyString());
        confirm(fourth).andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("LINK_USED"));
        assertThat(adminUserRepository.findById(owner.getId()).orElseThrow().getEmail()).isEqualTo(newEmail);
    }

    @Test
    void anEmailUsedByAnotherLoginIsRefusedWhenAsked() throws Exception {
        AdminUser other = support.createAdmin(masjid);
        mvc.perform(admin(put("/admin/account/details")).contentType(MediaType.APPLICATION_JSON).content(details(other.getEmail())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.email").exists());
    }

    // ── MG-229 · MG Console ──

    @Test
    void ourTeamInvitesResendsAndRemovesAdmins() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        adminUserRepository.save(AdminUser.builder()
                .email("staff-" + key + "@example.com").username("staff." + key).fullName("Yusuf Ahmed")
                .staffTeam("Onboarding team").platformStaff(true)
                .passwordHash(passwordEncoder.encode(TenantTestSupport.PASSWORD)).build());
        String staffToken = json(mvc.perform(post("/staff/auth/login").servletPath("/staff/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"staff." + key + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}"))
                .andExpect(status().isOk()).andReturn()).at("/data/accessToken").asText();
        String base = "/staff/masjids/" + masjid.getId() + "/admins";

        JsonNode list = staffData(staffToken, get(base));
        assertThat(list.at("/admins")).hasSize(1);

        String email = email("team");
        JsonNode invited = staffData(staffToken, post(base).contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Maryam Iqbal\",\"email\":\"" + email + "\",\"role\":\"owner\"}"));
        assertThat(invited.at("/invited/existingLogin").asBoolean()).isFalse();
        assertThat(invited.at("/admins")).hasSize(2);
        JsonNode maryam = invited.at("/admins/1");
        assertThat(maryam.at("/status").asText()).isEqualTo("invited");
        assertThat(maryam.at("/role").asText()).isEqualTo("owner");
        String first = linkSentTo(email, "reset-password");

        clearInvocations(emailService);
        staffData(staffToken, post(base + "/" + maryam.at("/id").asText() + "/resend"));
        linkSentTo(email, "reset-password");
        check(first).andExpect(jsonPath("$.data.status").value("replaced"));

        // The owner sees the person our team invited.
        assertThat(statusOf(email)).isEqualTo("invited");

        JsonNode removed = staffData(staffToken, delete(base + "/" + maryam.at("/id").asText()));
        assertThat(removed.at("/admins")).hasSize(1);
        mvc.perform(staff(staffToken, delete(base + "/" + owner.getId())))
                .andExpect(status().isBadRequest());
        // Only our team.
        mvc.perform(admin(get(base))).andExpect(status().isForbidden());
    }

    // ── Helpers ──

    private JsonNode invite(String name, String email) throws Exception {
        return data(post("/admin/account/admins").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"" + name + "\",\"email\":\"" + email + "\"}"));
    }

    private String statusOf(String email) throws Exception {
        for (JsonNode a : data(get("/admin/account")).at("/admins")) {
            if (a.at("/email").asText().equalsIgnoreCase(email)) return a.at("/status").asText();
        }
        throw new AssertionError("No admin " + email);
    }

    private static String adminId(JsonNode account, String email) {
        for (JsonNode a : account.at("/admins")) {
            if (a.at("/email").asText().equals(email)) return a.at("/id").asText();
        }
        throw new AssertionError("No admin " + email);
    }

    private String linkSentTo(String email, String page) {
        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(emailService, org.mockito.Mockito.atLeastOnce()).send(eq(email), anyString(), text.capture(), anyString());
        List<String> bodies = text.getAllValues();
        Matcher m = Pattern.compile(page + "\\?token=([A-Za-z0-9_-]+)").matcher(bodies.get(bodies.size() - 1));
        assertThat(m.find()).as("a %s link in the email to %s", page, email).isTrue();
        return m.group(1);
    }

    private ResultActions check(String link) throws Exception {
        return publicPost("/admin/auth/reset-password/check", "{\"token\":\"" + link + "\"}");
    }

    private ResultActions choose(String link, String password) throws Exception {
        return publicPost("/admin/auth/reset-password", "{\"token\":\"" + link + "\",\"newPassword\":\"" + password + "\"}");
    }

    private ResultActions renew(String link) throws Exception {
        return publicPost("/admin/auth/invite/renew", "{\"token\":\"" + link + "\"}");
    }

    private ResultActions confirm(String link) throws Exception {
        return publicPost("/admin/auth/confirm-email", "{\"token\":\"" + link + "\"}");
    }

    private ResultActions forgot(String email) throws Exception {
        return publicPost("/admin/auth/forgot-password", "{\"email\":\"" + email + "\"}");
    }

    private ResultActions publicPost(String path, String body) throws Exception {
        return mvc.perform(post(path).servletPath(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static String details(String email) {
        return "{\"fullName\":\"Test Admin\",\"mobile\":\"\",\"email\":\"" + email + "\"}";
    }

    private static List<String> names(JsonNode masjids) {
        List<String> names = new java.util.ArrayList<>();
        masjids.forEach(m -> names.add(m.at("/name").asText()));
        return names;
    }

    private static String email(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
    }

    private static String sha256(String token) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
    }

    private int refresh(Masjid m, String cookie) throws Exception {
        return mvc.perform(post("/admin/auth/refresh").servletPath("/admin/auth/refresh")
                        .header(TenantResolutionFilter.HEADER, m.getSlug())
                        .cookie(new Cookie("refreshToken", cookie)))
                .andReturn().getResponse().getStatus();
    }

    private MvcResult login(Masjid m, String email, String password) throws Exception {
        return mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, m.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        return json(mvc.perform(admin(request)).andExpect(status().isOk()).andReturn()).at("/data");
    }

    private JsonNode staffData(String staffToken, MockHttpServletRequestBuilder request) throws Exception {
        return json(mvc.perform(staff(staffToken, request)).andExpect(status().isOk()).andReturn()).at("/data");
    }

    private <T extends MockHttpServletRequestBuilder> T as(String bearer, Masjid m, T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + bearer).header(TenantResolutionFilter.HEADER, m.getSlug());
        return request;
    }

    private <T extends MockHttpServletRequestBuilder> T admin(T request) {
        return as(token, masjid, request);
    }

    private <T extends MockHttpServletRequestBuilder> T staff(String bearer, T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + bearer);
        return request;
    }
}

package com.masjidapp.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.AdminUserRepository;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** My account: details and email confirmation, password, and admin logins. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccountIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private AdminUserRepository adminUserRepository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser admin;
    private String token;
    private String refreshToken;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Account");
        admin = support.createAdmin(masjid);
        MvcResult login = login(admin.getEmail(), TenantTestSupport.PASSWORD);
        token = objectMapper.readTree(login.getResponse().getContentAsString()).at("/data/accessToken").asText();
        refreshToken = login.getResponse().getCookie("refreshToken").getValue();
    }

    @Test
    void detailsKeepNewEmailPendingUntilConfirmed() throws Exception {
        String newEmail = "new-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        JsonNode saved = data(put("/admin/account/details").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Yusuf Ali\",\"mobile\":\"07700 900123\",\"email\":\"" + newEmail + "\"}"));
        assertThat(saved.at("/me/fullName").asText()).isEqualTo("Yusuf Ali");
        assertThat(saved.at("/me/mobile").asText()).isEqualTo("07700 900123");
        assertThat(saved.at("/me/email").asText()).isEqualTo(admin.getEmail());
        assertThat(saved.at("/me/pendingEmail").asText()).isEqualTo(newEmail);

        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(emailService).send(eq(newEmail), anyString(), body.capture(), anyString());
        Matcher m = Pattern.compile("confirm-email\\?token=([A-Za-z0-9_-]+)").matcher(body.getValue());
        assertThat(m.find()).isTrue();

        mvc.perform(post("/admin/auth/confirm-email").servletPath("/admin/auth/confirm-email")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"nope\"}"))
                .andExpect(status().is4xxClientError());
        mvc.perform(post("/admin/auth/confirm-email").servletPath("/admin/auth/confirm-email")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"token\":\"" + m.group(1) + "\"}"))
                .andExpect(status().isOk());

        // The access token names the old email; the session carries on through a refresh.
        String refreshed = mvc.perform(post("/admin/auth/refresh").servletPath("/admin/auth/refresh")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .cookie(new Cookie("refreshToken", refreshToken)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        token = objectMapper.readTree(refreshed).at("/data/accessToken").asText();
        JsonNode after = data(get("/admin/account"));
        assertThat(after.at("/me/email").asText()).isEqualTo(newEmail);
        assertThat(after.at("/me/pendingEmail").isNull()).isTrue();
        verify(emailService).send(eq(admin.getEmail()), anyString(), anyString(), anyString());
    }

    @Test
    void passwordRulesAndOtherSessionsSignedOut() throws Exception {
        MvcResult other = login(admin.getEmail(), TenantTestSupport.PASSWORD);
        String otherRefresh = other.getResponse().getCookie("refreshToken").getValue();

        mvc.perform(admin(put("/admin/account/password")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"wrong\",\"newPassword\":\"abcdefg12\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.currentPassword").exists());
        mvc.perform(admin(put("/admin/account/password")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + TenantTestSupport.PASSWORD + "\",\"newPassword\":\"abcdefgh\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.newPassword").exists());

        mvc.perform(admin(put("/admin/account/password")).cookie(new Cookie("refreshToken", refreshToken))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"" + TenantTestSupport.PASSWORD + "\",\"newPassword\":\"Bismillah786\"}"))
                .andExpect(status().isOk());

        assertThat(refresh(refreshToken)).isEqualTo(200);
        assertThat(refresh(otherRefresh)).isNotEqualTo(200);
        login(admin.getEmail(), "Bismillah786");
    }

    @Test
    void inviteRemoveRestoreAndGuards() throws Exception {
        String email = "inv-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        JsonNode invited = data(post("/admin/account/admins").contentType(MediaType.APPLICATION_JSON)
                .content("{\"fullName\":\"Aisha Khan\",\"email\":\"" + email + "\"}"));
        assertThat(invited.at("/admins")).hasSize(2);
        JsonNode aisha = invited.at("/admins/1");
        assertThat(aisha.at("/status").asText()).isEqualTo("invited");
        assertThat(invited.at("/admins/0/you").asBoolean()).isTrue();
        verify(emailService).send(eq(email), anyString(), anyString(), anyString());

        mvc.perform(admin(post("/admin/account/admins")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"Aisha\",\"email\":\"" + email.toUpperCase() + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.email").exists());

        mvc.perform(admin(delete("/admin/account/admins/" + admin.getId())))
                .andExpect(status().isBadRequest());

        String id = aisha.at("/id").asText();
        clearInvocations(emailService);
        assertThat(data(post("/admin/account/admins/" + id + "/resend")).at("/admins/1/status").asText()).isEqualTo("invited");
        verify(emailService).send(eq(email), anyString(), anyString(), anyString());

        assertThat(data(delete("/admin/account/admins/" + id)).at("/admins")).hasSize(1);
        JsonNode restored = data(post("/admin/account/admins/" + id + "/restore"));
        assertThat(restored.at("/admins")).hasSize(2);
        assertThat(restored.at("/admins/1/status").asText()).isEqualTo("invited");

        // Another masjid's admin can't be removed from here.
        Masjid other = support.createMasjid("Masjid Elsewhere");
        AdminUser stranger = support.createAdmin(other);
        mvc.perform(admin(delete("/admin/account/admins/" + stranger.getId())))
                .andExpect(status().isNotFound());
    }

    @Test
    void ownersManageAdminsAndAMasjidKeepsAnOwner() throws Exception {
        // The masjid's first admin is its owner; login and /me say so.
        assertThat(data(get("/admin/account")).at("/me/role").asText()).isEqualTo("owner");
        assertThat(data(get("/admin/auth/me")).at("/masjidRole").asText()).isEqualTo("owner");

        AdminUser helper = support.createAdmin(masjid, com.masjidapp.entity.MasjidRole.admin);
        String helperToken = objectMapper.readTree(login(helper.getEmail(), TenantTestSupport.PASSWORD)
                .getResponse().getContentAsString()).at("/data/accessToken").asText();
        assertThat(objectMapper.readTree(login(helper.getEmail(), TenantTestSupport.PASSWORD)
                .getResponse().getContentAsString()).at("/data/user/masjidRole").asText()).isEqualTo("admin");

        // An admin can't invite, remove or promote anyone, nor themselves.
        mvc.perform(as(helperToken, post("/admin/account/admins")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"X\",\"email\":\"x-" + UUID.randomUUID().toString().substring(0, 6) + "@example.com\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("OWNER_ONLY"));
        mvc.perform(as(helperToken, delete("/admin/account/admins/" + admin.getId())))
                .andExpect(status().isForbidden());
        mvc.perform(as(helperToken, put("/admin/account/admins/" + helper.getId() + "/role"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"owner\"}"))
                .andExpect(status().isForbidden());
        // But they still see who is on the masjid.
        mvc.perform(as(helperToken, get("/admin/account")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.me.role").value("admin"));

        // The only owner can't step down or be removed.
        mvc.perform(admin(put("/admin/account/admins/" + admin.getId() + "/role"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"admin\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.role").exists());

        // Promote the helper; now the first owner may step down, and the helper can manage admins.
        JsonNode promoted = data(put("/admin/account/admins/" + helper.getId() + "/role")
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"owner\"}"));
        assertThat(promoted.at("/admins/1/role").asText()).isEqualTo("owner");
        data(put("/admin/account/admins/" + admin.getId() + "/role")
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"admin\"}"));
        mvc.perform(admin(post("/admin/account/admins")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"X\",\"email\":\"x@example.com\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(as(helperToken, delete("/admin/account/admins/" + admin.getId())))
                .andExpect(status().isOk());

        // An invite can make someone an owner straight away.
        String email = "own-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        JsonNode invited = objectMapper.readTree(mvc.perform(as(helperToken, post("/admin/account/admins"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"fullName\":\"New Owner\",\"email\":\"" + email + "\",\"role\":\"owner\"}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data");
        assertThat(invited.at("/admins/1/role").asText()).isEqualTo("owner");
    }

    @Test
    void onboardingProgressIsSavedUntilFinishedOrSkipped() throws Exception {
        // An admin from before onboarding existed has nothing to save.
        assertThat(data(get("/admin/auth/me")).at("/onboarding").isNull()).isTrue();
        mvc.perform(admin(put("/admin/account/onboarding")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"step\":1}"))
                .andExpect(status().isBadRequest());

        // Our team created this one: onboarding waits for them.
        AdminUser fresh = adminUserRepository.findById(admin.getId()).orElseThrow();
        fresh.setOnboardingStatus(AdminUser.ONBOARDING_PENDING);
        adminUserRepository.save(fresh);
        JsonNode me = data(get("/admin/auth/me"));
        assertThat(me.at("/onboarding/status").asText()).isEqualTo("pending");
        assertThat(me.at("/onboarding/step").asInt()).isZero();

        mvc.perform(admin(put("/admin/account/onboarding")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"step\":9}"))
                .andExpect(status().isBadRequest());
        JsonNode saved = data(put("/admin/account/onboarding").contentType(MediaType.APPLICATION_JSON)
                .content("{\"step\":3,\"donationsLater\":true}"));
        assertThat(saved.at("/step").asInt()).isEqualTo(3);
        assertThat(saved.at("/donationsLater").asBoolean()).isTrue();
        assertThat(data(get("/admin/auth/me")).at("/onboarding/step").asInt()).isEqualTo(3);

        assertThat(data(put("/admin/account/onboarding").contentType(MediaType.APPLICATION_JSON)
                .content("{\"step\":4,\"status\":\"skipped\"}")).at("/status").asText()).isEqualTo("skipped");
        // Once skipped it stays skipped.
        JsonNode after = data(put("/admin/account/onboarding").contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"pending\",\"step\":0}"));
        assertThat(after.at("/status").asText()).isEqualTo("skipped");
        assertThat(after.at("/step").asInt()).isEqualTo(4);
    }

    private int refresh(String cookie) throws Exception {
        return mvc.perform(post("/admin/auth/refresh").servletPath("/admin/auth/refresh")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .cookie(new Cookie("refreshToken", cookie)))
                .andReturn().getResponse().getStatus();
    }

    private MvcResult login(String email, String password) throws Exception {
        return mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + email + "\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        String body = mvc.perform(admin(request)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private <T extends MockHttpServletRequestBuilder> T as(String bearer, T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + bearer).header(TenantResolutionFilter.HEADER, masjid.getSlug());
        return request;
    }

    private <T extends MockHttpServletRequestBuilder> T admin(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + token).header(TenantResolutionFilter.HEADER, masjid.getSlug());
        return request;
    }
}

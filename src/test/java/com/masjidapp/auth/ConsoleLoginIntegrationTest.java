package com.masjidapp.auth;

import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.TenantTestSupport;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The shared console (admin.masjidguide.com): admins sign in with no masjid
 * address and land on their own masjid.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConsoleLoginIntegrationTest {

    private static final String CONSOLE_HOST = "admin.masjidguide.com";

    @Autowired private MockMvc mvc;
    @Autowired private TenantTestSupport support;
    @Autowired private AdminMasjidMembershipRepository membershipRepository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjidA;
    private Masjid masjidB;
    private AdminUser admin;

    @BeforeEach
    void setUp() {
        masjidA = support.createMasjid("Masjid A");
        masjidB = support.createMasjid("Masjid B");
        admin = support.createAdmin(masjidA);
        clearInvocations(emailService);
    }

    @Test
    void adminWithOneMasjidLandsOnIt() throws Exception {
        MvcResult result = mvc.perform(login(null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.masjid.id").value(masjidA.getId().toString()))
                .andExpect(jsonPath("$.data.masjid.slug").value(masjidA.getSlug()))
                .andReturn();
        String token = com.jayway.jsonpath.JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");

        // The token carries the masjid: admin pages work from the console host.
        mvc.perform(onConsole(get("/admin/settings"), "/admin/settings").header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Masjid A"));

        // Refresh from the console keeps the same masjid.
        Cookie refresh = result.getResponse().getCookie("refreshToken");
        mvc.perform(onConsole(post("/admin/auth/refresh"), "/admin/auth/refresh").cookie(refresh))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.masjid.id").value(masjidA.getId().toString()));
    }

    @Test
    void adminWithSeveralMasjidsChoosesOne() throws Exception {
        membershipRepository.save(AdminMasjidMembership.builder()
                .adminUserId(admin.getId()).masjidId(masjidB.getId()).build());

        mvc.perform(login(null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("MASJID_CHOICE_REQUIRED"))
                .andExpect(jsonPath("$.error.details.masjids.length()").value(2));

        mvc.perform(login(masjidB.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.masjid.id").value(masjidB.getId().toString()));
    }

    @Test
    void choosingAMasjidTheAdminDoesNotBelongToFailsLikeABadPassword() throws Exception {
        mvc.perform(login(masjidB.getId().toString())).andExpect(status().isUnauthorized());
    }

    @Test
    void forgotPasswordWorksFromTheConsole() throws Exception {
        mvc.perform(onConsole(post("/admin/auth/forgot-password"), "/admin/auth/forgot-password")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + admin.getEmail() + "\"}"))
                .andExpect(status().isOk());
        verify(emailService).send(eq(admin.getEmail()), anyString(),
                contains("https://admin.masjidguide.com/reset-password?token="), anyString());
    }

    @Test
    void masjidPagesStillNeedAMasjidOnTheConsole() throws Exception {
        mvc.perform(onConsole(get("/member/masjid"), "/member/masjid").header("X-API-KEY", "test-member-key"))
                .andExpect(status().isBadRequest());
    }

    private MockHttpServletRequestBuilder login(String masjidId) {
        String choice = masjidId == null ? "" : ",\"masjidId\":\"" + masjidId + "\"";
        return onConsole(post("/admin/auth/login"), "/admin/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\""
                        + choice + "}");
    }

    private static MockHttpServletRequestBuilder onConsole(MockHttpServletRequestBuilder builder, String path) {
        return builder.servletPath(path).with(r -> {
            r.setServerName(CONSOLE_HOST);
            return r;
        });
    }

}

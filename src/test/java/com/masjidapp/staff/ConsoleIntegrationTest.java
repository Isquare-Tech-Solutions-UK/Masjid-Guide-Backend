package com.masjidapp.staff;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.demo.DemoBooking;
import com.masjidapp.demo.DemoBookingRepository;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MG Console (MG-215): our team onboards a masjid with a username and temporary password, and manages it. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ConsoleIntegrationTest {

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AdminUserRepository adminUserRepository;
    @Autowired private DemoBookingRepository demoBookingRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private String staffUsername;
    private String staffToken;

    @BeforeEach
    void setUp() throws Exception {
        String key = UUID.randomUUID().toString().substring(0, 8);
        staffUsername = "yusuf." + key;
        adminUserRepository.save(AdminUser.builder()
                .email("yusuf-" + key + "@example.com")
                .username(staffUsername)
                .fullName("Yusuf Ahmed")
                .staffTeam("Onboarding team")
                .passwordHash(passwordEncoder.encode(TenantTestSupport.PASSWORD))
                .platformStaff(true)
                .build());
        staffToken = token(post("/staff/auth/login"), "/staff/auth/login",
                "{\"username\":\"" + staffUsername + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\",\"remember\":true}");
        clearInvocations(emailService);
    }

    @Test
    void staffSignInWithTheirUsernameAndSeeWhoTheyAre() throws Exception {
        mvc.perform(staff(get("/staff/me"), "/staff/me"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(staffUsername))
                .andExpect(jsonPath("$.data.team").value("Onboarding team"));

        mvc.perform(path(post("/staff/auth/login"), "/staff/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + staffUsername + "\",\"password\":\"wrong-password\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void onboardAMasjidThenItsAdminSignsInWithTheTemporaryPassword() throws Exception {
        String slug = slug();
        String username = "yasir." + slug;
        JsonNode created = json(mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON).content(onboard(slug, username, "Noor-4827-Kite", true, null)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.masjid.slug").value(slug))
                .andExpect(jsonPath("$.data.masjid.city").value("Leicester"))
                .andExpect(jsonPath("$.data.masjid.plan").value("starter"))
                .andExpect(jsonPath("$.data.masjid.products.app").value(true))
                .andExpect(jsonPath("$.data.masjid.lifecycle").value("setup"))
                .andExpect(jsonPath("$.data.username").value(username))
                .andExpect(jsonPath("$.data.temporaryPassword").value("Noor-4827-Kite"))
                .andExpect(jsonPath("$.data.validDays").value(7))
                .andExpect(jsonPath("$.data.emailedTo").value("yasir-" + slug + "@example.com"))
                .andReturn().getResponse().getContentAsString());
        String id = created.at("/data/masjid/id").asText();
        // The branded login email: plain text and HTML both carry the password.
        verify(emailService).send(eq("yasir-" + slug + "@example.com"), anyString(), contains("Noor-4827-Kite"),
                contains("Noor-4827-Kite"));

        // Same address, same username: refused.
        mvc.perform(staff(get("/staff/masjids/address-check?slug=" + slug), "/staff/masjids/address-check"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.usedBy.name").value("Masjid Ibrahim"))
                .andExpect(jsonPath("$.data.suggestions[0]").value(slug + "-masjid"));
        mvc.perform(staff(get("/staff/masjids/address-check?slug=www"), "/staff/masjids/address-check"))
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.problem").isNotEmpty());
        mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON).content(onboard(slug, "other.user", "Noor-4827-Kite", false, null)))
                .andExpect(status().isConflict());
        mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON).content(onboard(slug(), username, "Noor-4827-Kite", false, null)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.username").isNotEmpty());

        // The admin signs in with the username; the console tells them to choose their own password.
        mvc.perform(adminLogin(username, "Noor-4827-Kite", slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.user.mustChangePassword").value(true))
                // Their first sign-in opens the set-up (MG Dashboard 13).
                .andExpect(jsonPath("$.data.user.onboarding.status").value("pending"))
                .andExpect(jsonPath("$.data.user.onboarding.step").value(0));

        mvc.perform(staff(get("/staff/masjids/" + id), "/staff/masjids/" + id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Masjid Ibrahim"))
                .andExpect(jsonPath("$.data.phone").value("0116 251 0000"))
                .andExpect(jsonPath("$.data.charityNumber").value("1234567"))
                .andExpect(jsonPath("$.data.onboardedBy").value("Yusuf Ahmed"))
                .andExpect(jsonPath("$.data.adminLogin.username").value(username))
                .andExpect(jsonPath("$.data.adminLogin.role").value("Chair"))
                .andExpect(jsonPath("$.data.adminLogin.temporaryPassword").value(true))
                .andExpect(jsonPath("$.data.admin.firstLoginAt").isNotEmpty())
                .andExpect(jsonPath("$.data.setup[0].key").value("password"))
                .andExpect(jsonPath("$.data.setup[0].state").value("in_progress"))
                .andExpect(jsonPath("$.data.productStates.app").value("waiting"))
                .andExpect(jsonPath("$.data.productStates.screens").value("waiting"))  // Starter includes Screens
                .andExpect(jsonPath("$.data.recentActivity[0].type").isNotEmpty());
    }

    @Test
    void resetPasswordMakesANewTemporaryOne() throws Exception {
        String slug = slug();
        String username = "admin." + slug;
        String id = onboarded(slug, username);

        JsonNode reset = json(mvc.perform(staff(post("/staff/masjids/" + id + "/reset-password"),
                        "/staff/masjids/" + id + "/reset-password"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.username").value(username))
                .andReturn().getResponse().getContentAsString());
        String password = reset.at("/data/temporaryPassword").asText();
        assertThat(password).matches("[A-Za-z]+-\\d{4}-[A-Za-z]+");

        mvc.perform(adminLogin(username, "Noor-4827-Kite", slug)).andExpect(status().isUnauthorized());
        mvc.perform(adminLogin(username, password, slug)).andExpect(status().isOk());

        // Emailing needs the current temporary password.
        mvc.perform(staff(post("/staff/masjids/" + id + "/email-login"), "/staff/masjids/" + id + "/email-login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"temporaryPassword\":\"Noor-4827-Kite\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(staff(post("/staff/masjids/" + id + "/email-login"), "/staff/masjids/" + id + "/email-login")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"temporaryPassword\":\"" + password + "\"}"))
                .andExpect(status().isOk());
        verify(emailService).send(eq("yasir-" + slug + "@example.com"), anyString(), contains(password), contains(password));
    }

    @Test
    void pauseChangePlanAndRemove() throws Exception {
        String slug = slug();
        String id = onboarded(slug, "admin." + slug);

        mvc.perform(staff(post("/staff/masjids/" + id + "/status"), "/staff/masjids/" + id + "/status")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"suspended\",\"reason\":\"Plan not paid\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lifecycle").value("paused"))
                .andExpect(jsonPath("$.data.paused.reason").value("Plan not paid"))
                .andExpect(jsonPath("$.data.paused.by").value("Yusuf Ahmed"))
                .andExpect(jsonPath("$.data.productStates.pages").value("paused"));
        mvc.perform(path(get("/member/masjid"), "/member/masjid").header("X-API-KEY", "test-member-key")
                        .header(TenantResolutionFilter.HEADER, slug))
                .andExpect(status().isForbidden());
        mvc.perform(staff(post("/staff/masjids/" + id + "/status"), "/staff/masjids/" + id + "/status")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"active\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.paused").doesNotExist());

        // The plan decides the products; products sent by an older console are ignored.
        mvc.perform(staff(put("/staff/masjids/" + id + "/plan"), "/staff/masjids/" + id + "/plan")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"plan\":\"free\",\"products\":{\"app\":false,\"pages\":true,\"screens\":false}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plan").value("free"))
                .andExpect(jsonPath("$.data.products.app").value(true))
                .andExpect(jsonPath("$.data.products.screens").value(true))
                .andExpect(jsonPath("$.data.planSetBy").value("Yusuf Ahmed"));

        mvc.perform(staff(put("/staff/masjids/" + id), "/staff/masjids/" + id)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Masjid Ibrahim Trust\",\"phone\":\"\",\"address\":\"1 High St\",\"city\":\"Leicester\",\"postcode\":\"LE1 1AA\",\"country\":\"United Kingdom\",\"email\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Masjid Ibrahim Trust"));

        mvc.perform(staff(post("/staff/masjids/" + id + "/remove"), "/staff/masjids/" + id + "/remove")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirmName\":\"Masjid Ibrahim\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(staff(post("/staff/masjids/" + id + "/remove"), "/staff/masjids/" + id + "/remove")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"confirmName\":\"masjid ibrahim trust\"}"))
                .andExpect(status().isOk());
        mvc.perform(staff(get("/staff/masjids/" + id), "/staff/masjids/" + id)).andExpect(status().isNotFound());
        String list = mvc.perform(staff(get("/staff/masjids"), "/staff/masjids")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(list).doesNotContain(id);

        String activity = mvc.perform(staff(get("/staff/activity?masjidId=" + id), "/staff/activity"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(activity).contains("Paused the masjid · Reason: Plan not paid", "Turned the masjid back on",
                "Changed the plan from Starter to Free", "Removed the masjid", "Created the masjid");
    }

    @Test
    void ourTeamConfiguresWhatAPlanIncludes() throws Exception {
        JsonNode plans = json(mvc.perform(staff(get("/staff/plans"), "/staff/plans"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.plans[0].key").value("free"))
                .andExpect(jsonPath("$.data.plans[2].key").value("pro"))
                .andExpect(jsonPath("$.data.features[0].key").value("product.app"))
                .andReturn().getResponse().getContentAsString());
        JsonNode pro = plans.at("/data/plans/2/features");
        boolean slides = pro.get("tv.custom_slides").asBoolean();
        JsonNode screens = pro.get("tv.screens");

        try {
            mvc.perform(staff(put("/staff/plans/pro"), "/staff/plans/pro").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"features\":{\"tv.custom_slides\":" + !slides + ",\"tv.screens\":7}}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.features['tv.custom_slides']").value(!slides))
                    .andExpect(jsonPath("$.data.features['tv.screens']").value(7))
                    .andExpect(jsonPath("$.data.updatedBy").value("Yusuf Ahmed"));

            mvc.perform(path(get("/public/plans"), "/public/plans"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.plans[2].features['tv.screens']").value(7));

            String activity = mvc.perform(staff(get("/staff/activity"), "/staff/activity"))
                    .andReturn().getResponse().getContentAsString();
            assertThat(activity).contains("Set TV screens to 7", "on the Pro plan");
        } finally {
            mvc.perform(staff(put("/staff/plans/pro"), "/staff/plans/pro").contentType(MediaType.APPLICATION_JSON)
                            .content("{\"features\":{\"tv.custom_slides\":" + slides + ",\"tv.screens\":" + screens + "}}"))
                    .andExpect(status().isOk());
        }

        // Wrong keys and values are refused.
        mvc.perform(staff(put("/staff/plans/pro"), "/staff/plans/pro").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"features\":{\"tv.wallpaper\":true}}"))
                .andExpect(status().isBadRequest());
        mvc.perform(staff(put("/staff/plans/pro"), "/staff/plans/pro").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"features\":{\"tv.screens\":-1}}"))
                .andExpect(status().isBadRequest());
        mvc.perform(staff(put("/staff/plans/gold"), "/staff/plans/gold").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"features\":{}}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void callRequestsMoveToDone() throws Exception {
        DemoBooking hamza = booking("Masjid Hamza", "Sajid Ali");
        DemoBooking noor = booking("Masjid Noor", "Amina Khan");

        mvc.perform(staff(post("/staff/call-requests/" + hamza.getId() + "/not-a-fit"),
                        "/staff/call-requests/" + hamza.getId() + "/not-a-fit")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Not ready yet\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("not_a_fit"))
                .andExpect(jsonPath("$.data.reason").value("Not ready yet"))
                .andExpect(jsonPath("$.data.handledBy").value("Yusuf Ahmed"));

        String slug = slug();
        String masjidId = json(mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(onboard(slug, "amina." + slug, "Noor-4827-Kite", false, noor.getId())))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).at("/data/masjid/id").asText();

        mvc.perform(staff(get("/staff/call-requests/" + noor.getId()), "/staff/call-requests/" + noor.getId()))
                .andExpect(jsonPath("$.data.status").value("onboarded"))
                .andExpect(jsonPath("$.data.masjidId").value(masjidId))
                .andExpect(jsonPath("$.data.minutes").value(20));

        String all = mvc.perform(staff(get("/staff/activity"), "/staff/activity")).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(all).contains("Marked Masjid Hamza as not a fit · Reason: Not ready yet",
                "Started onboarding from the call request");

        mvc.perform(staff(get("/staff/activity.csv?type=call_request&days=30"), "/staff/activity.csv"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(org.hamcrest.Matchers.startsWith("When,Who,Team,What,Masjid,Type")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Masjid Hamza")));
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private String onboarded(String slug, String username) throws Exception {
        return json(mvc.perform(staff(post("/staff/masjids"), "/staff/masjids")
                        .contentType(MediaType.APPLICATION_JSON).content(onboard(slug, username, "Noor-4827-Kite", false, null)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString()).at("/data/masjid/id").asText();
    }

    private static String onboard(String slug, String username, String password, boolean email, UUID callRequestId) {
        return """
                {"details":{"name":"Masjid Ibrahim","phone":"0116 251 0000","address":"12 Evington Rd","city":"Leicester",
                  "postcode":"LE2 1HL","country":"United Kingdom","charityNumber":"1234567","email":"info@example.com"},
                 "slug":"%s",
                 "admin":{"fullName":"Yasir Mahmood","role":"Chair","email":"yasir-%s@example.com","mobile":"07700 900123",
                  "username":"%s","temporaryPassword":"%s"},
                 "plan":"starter","products":{"app":true,"pages":true,"screens":false},
                 "emailLoginDetails":%s%s}
                """.formatted(slug, slug, username, password, email,
                callRequestId == null ? "" : ",\"callRequestId\":\"" + callRequestId + "\"");
    }

    private DemoBooking booking(String masjid, String person) {
        Instant at = Instant.now().plus(ThreadLocalRandom.current().nextInt(10, 100_000), ChronoUnit.MINUTES)
                .truncatedTo(ChronoUnit.MINUTES);
        return demoBookingRepository.save(DemoBooking.builder()
                .startsAt(at)
                .name(person)
                .email(person.toLowerCase().replace(' ', '.') + "@example.com")
                .masjidName(masjid)
                .town("Coventry")
                .phone("07700 900456")
                .createdAt(Instant.now())
                .build());
    }

    private MockHttpServletRequestBuilder staff(MockHttpServletRequestBuilder builder, String servletPath) {
        return path(builder, servletPath).header("Authorization", "Bearer " + staffToken);
    }

    private MockHttpServletRequestBuilder adminLogin(String login, String password, String slug) {
        return path(post("/admin/auth/login"), "/admin/auth/login")
                .header(TenantResolutionFilter.HEADER, slug)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + login + "\",\"password\":\"" + password + "\"}");
    }

    private String token(MockHttpServletRequestBuilder builder, String servletPath, String body) throws Exception {
        return json(mvc.perform(path(builder, servletPath).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString()).at("/data/accessToken").asText();
    }

    private JsonNode json(String body) throws Exception {
        return objectMapper.readTree(body);
    }

    private static MockHttpServletRequestBuilder path(MockHttpServletRequestBuilder builder, String servletPath) {
        return builder.servletPath(servletPath);
    }

    private static String slug() {
        return "c" + UUID.randomUUID().toString().substring(0, 8);
    }
}

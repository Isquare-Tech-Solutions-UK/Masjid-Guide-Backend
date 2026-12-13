package com.masjidapp.tenant;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Announcement;
import com.masjidapp.entity.AnnouncementStatus;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.AnnouncementRepository;
import com.masjidapp.service.FcmService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Two masjids side by side: each must only ever see its own data, through
 * every way a masjid is chosen (header, subdomain, token) and down to the
 * database's own row-level security.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MultiTenancyIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private AnnouncementRepository announcementRepository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private ScheduledAnnouncementJob scheduledAnnouncementJob;

    @MockitoBean private FcmService fcmService;

    private Masjid masjidA;
    private Masjid masjidB;
    private AdminUser adminA;

    @BeforeEach
    void setUp() {
        masjidA = support.createMasjid("Masjid A");
        masjidB = support.createMasjid("Masjid B");
        adminA = support.createAdmin(masjidA);
    }

    // ── Choosing the masjid ─────────────────────────────────────────────

    @Test
    void headerPicksTheMasjid() throws Exception {
        mvc.perform(member("/member/masjid").header(TenantResolutionFilter.HEADER, masjidA.getId().toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Masjid A"));
        mvc.perform(member("/member/masjid").header(TenantResolutionFilter.HEADER, masjidB.getSlug()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Masjid B"));
    }

    @Test
    void subdomainPicksTheMasjid() throws Exception {
        mvc.perform(member("/member/masjid").with(r -> {
                    r.setServerName(masjidB.getSlug() + ".masjidguide.com");
                    return r;
                }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Masjid B"));
    }

    @Test
    void requestWithoutMasjidIsRefused() throws Exception {
        mvc.perform(member("/member/masjid"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("MASJID_REQUIRED"));
    }

    @Test
    void unknownMasjidIsNotFound() throws Exception {
        mvc.perform(member("/member/masjid").header(TenantResolutionFilter.HEADER, "no-such-masjid"))
                .andExpect(status().isNotFound());
        mvc.perform(member("/member/masjid").with(r -> {
                    r.setServerName("no-such-masjid.masjidguide.com");
                    return r;
                }))
                .andExpect(status().isNotFound());
    }

    @Test
    void reservedSubdomainIsNotAMasjid() throws Exception {
        mvc.perform(member("/member/masjid").with(r -> {
                    r.setServerName("www.masjidguide.com");
                    return r;
                }))
                .andExpect(status().isBadRequest());
    }

    // ── Admin tokens are bound to one masjid ────────────────────────────

    @Test
    void protectedAdminRequestsRequireAuthenticationBeforeTenantResolution() throws Exception {
        mvc.perform(withPath(get("/admin/settings"), "/admin/settings"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTHENTICATION_REQUIRED"));
        mvc.perform(withPath(get("/admin/settings"), "/admin/settings")
                        .header("Authorization", "Bearer invalid")
                        .header(TenantResolutionFilter.HEADER, masjidA.getSlug()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("AUTHENTICATION_REQUIRED"));
    }

    @Test
    void adminSignsInToOwnMasjidAndSeesOnlyItsSettings() throws Exception {
        String token = login(adminA, masjidA);

        mvc.perform(withPath(get("/admin/settings"), "/admin/settings")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Masjid A"));
    }

    @Test
    void adminTokenCannotBeUsedForAnotherMasjid() throws Exception {
        String token = login(adminA, masjidA);

        mvc.perform(withPath(get("/admin/settings"), "/admin/settings")
                        .header("Authorization", "Bearer " + token)
                        .header(TenantResolutionFilter.HEADER, masjidB.getId().toString()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("MASJID_MISMATCH"));
    }

    @Test
    void adminCannotSignInToAMasjidTheyDoNotBelongTo() throws Exception {
        mvc.perform(loginRequest(adminA, masjidB))
                .andExpect(status().isUnauthorized());
    }

    // ── Data isolation below the web layer ──────────────────────────────

    @Test
    void repositoriesOnlySeeTheCurrentMasjid() {
        Announcement a = announcement(masjidA, "A news", AnnouncementStatus.sent, null);
        Announcement b = announcement(masjidB, "B news", AnnouncementStatus.sent, null);

        List<UUID> seenByA = TenantContext.runAs(masjidA.getId(),
                () -> announcementRepository.findAll().stream().map(Announcement::getId).toList());
        assertThat(seenByA).contains(a.getId()).doesNotContain(b.getId());

        assertThat(TenantContext.runAs(masjidA.getId(), () -> announcementRepository.findById(b.getId())))
                .isEmpty();
        assertThat(a.getMasjidId()).isEqualTo(masjidA.getId());
    }

    @Test
    void noMasjidMeansNoRows() {
        announcement(masjidA, "A news", AnnouncementStatus.sent, null);
        assertThat(announcementRepository.findAll()).isEmpty();
    }

    @Test
    void rowLevelSecurityHidesOtherMasjidsFromPlainSql() {
        Announcement b = announcement(masjidB, "B news", AnnouncementStatus.sent, null);

        Integer visible = TenantContext.runAs(masjidA.getId(), () -> jdbc.queryForObject(
                "SELECT count(*) FROM announcements WHERE id = ?", Integer.class, b.getId()));
        assertThat(visible).isZero();

        Integer visibleToRoot = TenantContext.runAsRoot(() -> jdbc.queryForObject(
                "SELECT count(*) FROM announcements WHERE id = ?", Integer.class, b.getId()));
        assertThat(visibleToRoot).isOne();
    }

    @Test
    void rowLevelSecurityRefusesWritesIntoAnotherMasjid() {
        assertThatThrownBy(() -> TenantContext.runAs(masjidA.getId(), () -> jdbc.update(
                "INSERT INTO announcements (masjid_id, title, message, status) VALUES (?, 'x', 'x', 'draft')",
                masjidB.getId())))
                .rootCause().hasMessageContaining("row-level security");
    }

    @Test
    void appDoesNotConnectAsSuperuser() {
        Boolean superuser = jdbc.queryForObject(
                "SELECT rolsuper FROM pg_roles WHERE rolname = current_user", Boolean.class);
        assertThat(superuser).as("superusers skip row-level security").isFalse();
    }

    // ── Scheduled announcements ─────────────────────────────────────────

    @Test
    void dueScheduledAnnouncementsAreSentPerMasjid() {
        // The job reads the clock in each masjid's own zone (Europe/London by
        // default), so the test does too: on a Mac in another zone, "two hours
        // ago" would otherwise still be in the future. The title is unique, so an
        // announcement left behind by an earlier run on the same database is not counted.
        LocalDateTime now = LocalDateTime.now(CurrentMasjid.zoneOf(masjidA));
        String title = "Due " + java.util.UUID.randomUUID();
        Announcement due = announcement(masjidA, title, AnnouncementStatus.scheduled, now.minusHours(2));
        Announcement later = announcement(masjidB, "Later", AnnouncementStatus.scheduled, now.plusDays(2));
        clearInvocations(fcmService);

        scheduledAnnouncementJob.run();

        Announcement dueAfter = TenantContext.runAs(masjidA.getId(),
                () -> announcementRepository.findById(due.getId()).orElseThrow());
        Announcement laterAfter = TenantContext.runAs(masjidB.getId(),
                () -> announcementRepository.findById(later.getId()).orElseThrow());

        assertThat(dueAfter.getStatus()).isEqualTo(AnnouncementStatus.sent);
        assertThat(dueAfter.getNotificationSent()).isTrue();
        assertThat(laterAfter.getStatus()).isEqualTo(AnnouncementStatus.scheduled);
        verify(fcmService, times(1)).sendToTopic(anyString(), eq(title), anyString(), any());
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private Announcement announcement(Masjid masjid, String title, AnnouncementStatus status,
                                      LocalDateTime scheduledAt) {
        return TenantContext.runAs(masjid.getId(), () -> announcementRepository.save(Announcement.builder()
                .title(title)
                .message(title + " body")
                .status(status)
                .scheduledAt(scheduledAt)
                .build()));
    }

    private String login(AdminUser admin, Masjid masjid) throws Exception {
        String body = mvc.perform(loginRequest(admin, masjid))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode json = objectMapper.readTree(body);
        return json.at("/data/accessToken").asText();
    }

    private MockHttpServletRequestBuilder loginRequest(AdminUser admin, Masjid masjid) {
        return withPath(post("/admin/auth/login"), "/admin/auth/login")
                .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"" + admin.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}");
    }

    private static MockHttpServletRequestBuilder member(String path) {
        return withPath(get(path), path).header("X-API-KEY", API_KEY);
    }

    /** The filters read getServletPath(), which MockMvc leaves empty unless set. */
    private static MockHttpServletRequestBuilder withPath(MockHttpServletRequestBuilder builder, String path) {
        return builder.servletPath(path);
    }
}

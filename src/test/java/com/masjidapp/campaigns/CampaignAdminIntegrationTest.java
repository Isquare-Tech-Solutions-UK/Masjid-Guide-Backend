package com.masjidapp.campaigns;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Campaign;
import com.masjidapp.entity.Donation;
import com.masjidapp.entity.DonationStatus;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.CampaignRepository;
import com.masjidapp.repository.DonationRepository;
import com.masjidapp.service.DonationService;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import com.masjidapp.tenant.TenantContext;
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

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** What the admin donations screens need: display options, filters, counts, stats, donor search, ending with thanks and the report. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CampaignAdminIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private CampaignRepository campaignRepository;
    @Autowired private DonationRepository donationRepository;
    @Autowired private DonationService donationService;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private S3Service s3Service;

    private Masjid masjid;
    private AdminUser admin;
    private String token;

    @BeforeEach
    void setUp() throws Exception {
        masjid = support.createMasjid("Masjid Donations Admin");
        admin = support.createAdmin(masjid);
        token = adminToken();
    }

    @Test
    void createKeepsDisplayOptionsAndUpdateChangesDates() throws Exception {
        LocalDate start = LocalDate.now().plusDays(3);
        JsonNode c = create("{\"title\":\"Masjid Roof Repairs\",\"description\":\"Fix the roof.\",\"category\":\"Masjid development\","
                + "\"goalAmount\":20000,\"startDate\":\"" + start + "\",\"status\":\"draft\",\"showOnTv\":true,"
                + "\"closeOnGoal\":false,\"suggestedAmounts\":[100,25,50],\"showRecentDonors\":false}");

        assertThat(c.at("/showOnApp").asBoolean()).isTrue();
        assertThat(c.at("/showOnWebsite").asBoolean()).isTrue();
        assertThat(c.at("/showOnTv").asBoolean()).isTrue();
        assertThat(c.at("/closeOnGoal").asBoolean()).isFalse();
        assertThat(c.at("/showRecentDonors").asBoolean()).isFalse();
        assertThat(c.at("/suggestedAmounts").toString()).isEqualTo("[25,50,100]");

        String id = c.at("/id").asText();
        LocalDate end = start.plusDays(30);
        String body = mvc.perform(admin(put("/admin/campaigns/" + id)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Masjid Roof Repairs\",\"description\":\"Fix the roof.\",\"category\":\"Masjid development\",\"goalAmount\":20000,"
                                + "\"startDate\":\"" + start.plusDays(1) + "\",\"endDate\":\"" + end + "\",\"status\":\"draft\",\"showOnTv\":false}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        JsonNode updated = objectMapper.readTree(body).at("/data");
        assertThat(updated.at("/startDate").asText()).isEqualTo(start.plusDays(1).toString());
        assertThat(updated.at("/endDate").asText()).isEqualTo(end.toString());
        assertThat(updated.at("/showOnTv").asBoolean()).isFalse();
        assertThat(updated.at("/closeOnGoal").asBoolean()).isFalse();
    }

    @Test
    void aNewLiveAppealIsPushedToTheAppOnce() throws Exception {
        create(json("Roof Repairs", "draft"));
        verify(fcmService, never()).sendToTopic(anyString(), anyString(), anyString(), anyMap());

        String id = create(json("Winter Warmth Appeal", "active")).at("/id").asText();
        verify(fcmService).sendToTopic(
                eq("m-" + masjid.getId() + "-announcements"),
                eq("New appeal: Winter Warmth Appeal"),
                eq("x"),
                eq(Map.of("type", "campaign", "id", id)));

        // Pausing and resuming a live appeal doesn't push it again.
        for (String status : new String[] {"paused", "active"}) {
            mvc.perform(admin(patch("/admin/campaigns/" + id + "/status")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"status\":\"" + status + "\"}"))
                    .andExpect(status().isOk());
        }
        verify(fcmService, times(1)).sendToTopic(anyString(), anyString(), anyString(), anyMap());
    }

    @Test
    void publishingADraftPushesItUnlessItIsHiddenFromTheApp() throws Exception {
        String draft = create(json("Youth Centre Fund", "draft")).at("/id").asText();
        mvc.perform(admin(patch("/admin/campaigns/" + draft + "/status")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"active\"}"))
                .andExpect(status().isOk());
        verify(fcmService).sendToTopic(anyString(), eq("New appeal: Youth Centre Fund"), anyString(), anyMap());

        create("{\"title\":\"Website only\",\"description\":\"x\",\"category\":\"Other\",\"goalAmount\":100,"
                + "\"startDate\":\"" + LocalDate.now() + "\",\"status\":\"active\",\"showOnApp\":false}");
        verify(fcmService, never()).sendToTopic(anyString(), eq("New appeal: Website only"), anyString(), anyMap());
    }

    @Test
    void campaignMustShowSomewhere() throws Exception {
        mvc.perform(admin(post("/admin/campaigns")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Nowhere\",\"description\":\"x\",\"category\":\"Other\",\"goalAmount\":100,"
                                + "\"startDate\":\"" + LocalDate.now() + "\",\"showOnApp\":false,\"showOnWebsite\":false}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void filtersSearchAndCountsUseTheScreensNames() throws Exception {
        create(json("Youth Centre Fund", "active"));
        create(json("Winter Warmth Appeal", "active"));
        create(json("Roof Repairs", "draft"));
        String ended = create(json("Fun Day Fund", "active")).at("/id").asText();
        mvc.perform(admin(patch("/admin/campaigns/" + ended + "/status")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"cancelled\",\"thankYouMessage\":\"JazakAllahu khayran\"}"))
                .andExpect(status().isOk());

        JsonNode counts = data(get("/admin/campaigns/counts"));
        assertThat(counts.at("/all").asLong()).isEqualTo(4);
        assertThat(counts.at("/active").asLong()).isEqualTo(2);
        assertThat(counts.at("/draft").asLong()).isEqualTo(1);
        assertThat(counts.at("/ended").asLong()).isEqualTo(1);
        assertThat(data(get("/admin/campaigns/counts?search=fund")).at("/all").asLong()).isEqualTo(2);

        JsonNode endedList = data(get("/admin/campaigns?status=ended"));
        assertThat(endedList.at("/content").size()).isEqualTo(1);
        assertThat(endedList.at("/content/0/thankYouMessage").asText()).isEqualTo("JazakAllahu khayran");

        JsonNode all = data(get("/admin/campaigns?size=10"));
        assertThat(all.at("/content/0/status").asText()).isEqualTo("active");
        assertThat(all.at("/content/3/status").asText()).isEqualTo("cancelled");
        assertThat(data(get("/admin/campaigns?search=winter")).at("/content/0/title").asText()).isEqualTo("Winter Warmth Appeal");
    }

    @Test
    void donorSearchStatsAndReport() throws Exception {
        UUID id = UUID.fromString(create(json("Youth Centre Fund", "active")).at("/id").asText());
        donate(id, "Aisha Khan", false, true, "50");
        donate(id, "Secret Sam", true, false, "25");
        donate(id, "Yusuf M.", false, false, "100");

        JsonNode found = data(get("/admin/campaigns/" + id + "/donations?search=aisha"));
        assertThat(found.at("/content").size()).isEqualTo(1);
        assertThat(data(get("/admin/campaigns/" + id + "/donations?search=sam")).at("/content").size()).isZero();

        JsonNode campaign = data(get("/admin/campaigns/" + id));
        assertThat(campaign.at("/donorCount").asInt()).isEqualTo(3);
        assertThat(campaign.at("/feeCoveredPercent").asInt()).isEqualTo(33);

        String summary = mvc.perform(member(get("/member/donations/summary"))).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        JsonNode year = objectMapper.readTree(summary).at("/data");
        assertThat(year.at("/raisedThisYear").decimalValue()).isEqualByComparingTo("175");
        assertThat(year.at("/donationsThisYear").asLong()).isEqualTo(3);
        assertThat(year.at("/year").asInt()).isEqualTo(LocalDate.now().getYear());

        JsonNode stats = data(get("/admin/campaigns/stats"));
        assertThat(stats.at("/raisedThisMonth").decimalValue()).isEqualByComparingTo("175");
        assertThat(stats.at("/donorsThisMonth").asLong()).isEqualTo(3);
        assertThat(stats.at("/liveCampaigns").asLong()).isEqualTo(1);

        LocalDate today = LocalDate.now();
        JsonNode report = data(get("/admin/campaigns/donations/report?from=" + today.minusDays(1) + "&to=" + today.plusDays(1)));
        assertThat(report.at("/count").asInt()).isEqualTo(3);
        assertThat(report.at("/total").decimalValue()).isEqualByComparingTo("175");
        assertThat(report.at("/content").toString()).contains("Anonymous").doesNotContain("Secret Sam");

        JsonNode noNames = data(get("/admin/campaigns/donations/report?includeNames=false&from=" + today.minusDays(1) + "&to=" + today.plusDays(1)));
        assertThat(noNames.at("/content").toString()).doesNotContain("Aisha");
    }

    @Test
    void closesOnGoalAndMembersSeeOnlyTheirChannel() throws Exception {
        UUID id = UUID.fromString(create("{\"title\":\"Small Goal\",\"description\":\"x\",\"category\":\"Other\",\"goalAmount\":100,"
                + "\"startDate\":\"" + LocalDate.now() + "\",\"status\":\"active\",\"showOnWebsite\":false}").at("/id").asText());

        String app = mvc.perform(member(get("/member/campaigns?channel=app"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        String web = mvc.perform(member(get("/member/campaigns?channel=website"))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(app).contains("Small Goal");
        assertThat(web).doesNotContain("Small Goal");

        UUID donationId = TenantContext.runAs(masjid.getId(), () -> {
            Campaign campaign = campaignRepository.findById(id).orElseThrow();
            return donationRepository.save(Donation.builder().campaign(campaign).donorName("Big Giver")
                    .amount(new BigDecimal("120")).totalCharged(new BigDecimal("120")).status(DonationStatus.pending).createdAt(Instant.now()).build()).getId();
        });
        TenantContext.runAs(masjid.getId(), () -> donationService.updateCampaignDonationStatus(donationId.toString(), id.toString(), new BigDecimal("120")));

        assertThat(data(get("/admin/campaigns/" + id)).at("/status").asText()).isEqualTo("completed");
    }

    private void donate(UUID campaignId, String name, boolean anonymous, boolean coverFee, String amount) {
        TenantContext.runAs(masjid.getId(), () -> {
            Campaign campaign = campaignRepository.findById(campaignId).orElseThrow();
            donationRepository.save(Donation.builder().campaign(campaign).donorName(name).anonymous(anonymous)
                    .coverFee(coverFee).amount(new BigDecimal(amount)).totalCharged(new BigDecimal(amount)).currency("GBP")
                    .status(DonationStatus.completed).completedAt(Instant.now()).createdAt(Instant.now()).build());
        });
    }

    private static String json(String title, String status) {
        return "{\"title\":\"" + title + "\",\"description\":\"x\",\"category\":\"Other\",\"goalAmount\":1000,"
                + "\"startDate\":\"" + LocalDate.now() + "\",\"status\":\"" + status + "\"}";
    }

    private JsonNode create(String json) throws Exception {
        String body = mvc.perform(admin(post("/admin/campaigns")).contentType(MediaType.APPLICATION_JSON).content(json))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private JsonNode data(MockHttpServletRequestBuilder request) throws Exception {
        String body = mvc.perform(admin(request)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data");
    }

    private <T extends MockHttpServletRequestBuilder> T admin(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("Authorization", "Bearer " + token)
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
        return request;
    }

    private <T extends MockHttpServletRequestBuilder> T member(T request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        request.servletPath(path).header("X-API-KEY", API_KEY)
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

package com.masjidapp.campaigns;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.Masjid;
import com.masjidapp.service.FcmService;
import com.masjidapp.tenant.CampaignEndJob;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CampaignTotalsAndEndIntegrationTest {

    private static final String API_KEY = "test-member-key";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private CampaignEndJob campaignEndJob;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;

    private Masjid masjid;

    @BeforeEach
    void setUp() {
        masjid = support.createMasjid("Masjid Totals");
    }

    @Test
    void memberTotalsComeFromCompletedDonationsNotTheStoredCounter() throws Exception {
        TenantContext.runAs(masjid.getId(), () -> {
            // The stored counter says 500 from 9 donors, but only two gifts completed.
            UUID campaign = campaign("Roof", "current_date + 10", "500", 9);
            donation(campaign, "25.00", "completed");
            donation(campaign, "15.00", "completed");
            donation(campaign, "99.00", "pending");
        });

        JsonNode first = campaigns().get(0);
        assertThat(first.get("raisedAmount").decimalValue()).isEqualByComparingTo("40");
        assertThat(first.get("donorCount").asInt()).isEqualTo(2);
    }

    @Test
    void campaignsPastTheirEndDateAreCompleted() throws Exception {
        UUID[] ids = TenantContext.runAs(masjid.getId(), () -> new UUID[] {
                campaign("Ended", "current_date - 2", "0", 0),
                campaign("Ends today", "current_date", "0", 0),
                campaign("No end", "NULL", "0", 0)});

        campaignEndJob.run();

        TenantContext.runAs(masjid.getId(), () -> {
            assertThat(statusOf(ids[0])).isEqualTo("completed");
            assertThat(statusOf(ids[1])).isEqualTo("active");
            assertThat(statusOf(ids[2])).isEqualTo("active");
            assertThat(jdbc.queryForObject("SELECT ended_at IS NOT NULL FROM campaigns WHERE id = ?", Boolean.class, ids[0])).isTrue();
        });
        JsonNode live = campaigns();
        assertThat(live).hasSize(2);
    }

    private JsonNode campaigns() throws Exception {
        String body = mvc.perform(get("/member/campaigns").servletPath("/member/campaigns")
                        .header("X-API-KEY", API_KEY)
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/content");
    }

    private UUID campaign(String title, String endDateSql, String raised, int donors) {
        return jdbc.queryForObject("INSERT INTO campaigns (masjid_id, title, description, category, status, goal_amount, "
                        + "raised_amount, donor_count, start_date, end_date) "
                        + "VALUES (?, ?, 'd', 'development', 'active', 1000, ?::numeric, ?, current_date - 20, " + endDateSql + ") RETURNING id",
                UUID.class, masjid.getId(), title, raised, donors);
    }

    private void donation(UUID campaign, String amount, String status) {
        jdbc.update("""
                INSERT INTO donations (masjid_id, campaign_id, amount, total_charged, status, completed_at)
                VALUES (?, ?, ?::numeric, ?::numeric, ?::donation_status, now())
                """, masjid.getId(), campaign, amount, amount, status);
    }

    private String statusOf(UUID id) {
        return jdbc.queryForObject("SELECT status::text FROM campaigns WHERE id = ?", String.class, id);
    }
}

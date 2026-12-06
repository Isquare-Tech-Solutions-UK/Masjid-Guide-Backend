package com.masjidapp.stripe;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.impl.StripeWebhookServiceImpl;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.tenant.TenantResolutionFilter;
import com.masjidapp.tenant.TenantTestSupport;
import com.stripe.model.Balance;
import com.stripe.net.RequestOptions;
import org.junit.jupiter.api.BeforeEach;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Each masjid takes donations with its own Stripe account and its own webhook endpoint. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class StripePerMasjidIntegrationTest {

    private static final String WEBHOOK_SECRET = "whsec_test_secret";

    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private TenantTestSupport support;
    @Autowired private SettingsRepository settingsRepository;

    @MockitoBean private EmailService emailService;
    @MockitoBean private FcmService fcmService;
    @MockitoBean private StripeWebhookServiceImpl webhookService;

    private Masjid masjid;
    private AdminUser admin;

    @BeforeEach
    void setUp() {
        masjid = support.createMasjid("Masjid Stripe");
        admin = support.createAdmin(masjid);
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings settings = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            settings.setStripeWebhookSecret(WEBHOOK_SECRET);
            settingsRepository.save(settings);
        });
    }

    @Test
    void statusShowsTheMasjidsWebhookUrlAndEvents() throws Exception {
        mvc.perform(admin(get("/admin/settings/stripe")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.webhookUrl")
                        .value("https://api.masjidguide.com/api/v1/webhooks/stripe/" + masjid.getId()))
                .andExpect(jsonPath("$.data.webhookEvents[0]").value("payment_intent.succeeded"))
                .andExpect(jsonPath("$.data.webhookEvents.length()").value(3));
    }

    @Test
    void checkingKeysExplainsWhatIsWrongWithoutSaving() throws Exception {
        mvc.perform(admin(post("/admin/settings/stripe/keys/check"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publishableKey\":\"nope\",\"secretKey\":\"sk_test_x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(admin(post("/admin/settings/stripe/keys/check"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publishableKey\":\"pk_live_x\",\"secretKey\":\"sk_test_x\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(admin(get("/admin/settings/stripe")))
                .andExpect(jsonPath("$.data.connected").value(false));
    }

    @Test
    void keyMistakesComeBackOnTheirField() throws Exception {
        mvc.perform(admin(post("/admin/settings/stripe/keys/check"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publishableKey\":\"nope\",\"secretKey\":\"sk_test_x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.publishableKey").exists());
        // No secret key is saved yet, so leaving it empty is an error on that field.
        mvc.perform(admin(put("/admin/settings/stripe/keys"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publishableKey\":\"pk_test_x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.secretKey").exists());
    }

    @Test
    void updatingKeepsTheSavedSecretsAndRecordsWhoChangedThem() throws Exception {
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings settings = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            settings.setStripePublishableKey("pk_test_old");
            settings.setStripeSecretKey("sk_test_0123456789abcd4f2a");
            settings.setStripeKeyMode("test");
            settingsRepository.save(settings);
        });
        try (MockedStatic<Balance> balance = Mockito.mockStatic(Balance.class)) {
            balance.when(() -> Balance.retrieve(any(RequestOptions.class))).thenReturn(new Balance());
            mvc.perform(admin(put("/admin/settings/stripe/keys"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"publishableKey\":\"pk_test_new\",\"secretKey\":\"\",\"webhookSecret\":\"\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.publishableKey").value("pk_test_new"))
                    .andExpect(jsonPath("$.data.secretKeyLast4").value("4f2a"))
                    .andExpect(jsonPath("$.data.webhookConfigured").value(true))
                    .andExpect(jsonPath("$.data.keysUpdatedBy").value(admin.getFullName() != null ? admin.getFullName() : admin.getEmail()));
        }
    }

    @Test
    void donationOptionsChangeOneAtATimeAndReachMembers() throws Exception {
        mvc.perform(admin(get("/admin/settings/donations")))
                .andExpect(jsonPath("$.data.coverFee").value(true))
                .andExpect(jsonPath("$.data.anonymous").value(true))
                .andExpect(jsonPath("$.data.recentDonors").value(true));
        mvc.perform(admin(patch("/admin/settings/donations")).contentType(MediaType.APPLICATION_JSON).content("{\"anonymous\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.anonymous").value(false))
                .andExpect(jsonPath("$.data.coverFee").value(true));
        String path = "/member/stripe/donation-options";
        mvc.perform(get(path).servletPath(path).header("X-API-KEY", "test-member-key").header(TenantResolutionFilter.HEADER, masjid.getSlug()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.anonymous").value(false))
                .andExpect(jsonPath("$.data.feePercent").value(0.015))
                .andExpect(jsonPath("$.data.feeFixed").value(0.20));
    }

    @Test
    void webhookHandlesOnlyThisMasjidsIntents() throws Exception {
        mvc.perform(webhook(intentEvent(UUID.randomUUID()))).andExpect(status().isOk());
        verify(webhookService, never()).handlePaymentIntentSucceeded(any());

        mvc.perform(webhook(intentEvent(masjid.getId()))).andExpect(status().isOk());
        verify(webhookService).handlePaymentIntentSucceeded(any());
    }

    @Test
    void webhookRejectsAWrongSignature() throws Exception {
        String payload = intentEvent(masjid.getId());
        mvc.perform(post("/webhooks/stripe/" + masjid.getId()).servletPath("/webhooks/stripe/" + masjid.getId())
                        .header("Stripe-Signature", signature(payload, "whsec_someone_else"))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());
        verify(webhookService, never()).handlePaymentIntentSucceeded(any());
    }

    private static String intentEvent(UUID masjidId) {
        return """
                {"id":"evt_%s","object":"event","type":"payment_intent.succeeded","api_version":"2024-06-20",
                 "data":{"object":{"id":"pi_1","object":"payment_intent","status":"succeeded",
                   "metadata":{"masjidId":"%s","donationId":"%s","campaignId":"c","donationAmount":"5.00"}}}}
                """.formatted(UUID.randomUUID(), masjidId, UUID.randomUUID());
    }

    private MockHttpServletRequestBuilder webhook(String payload) throws Exception {
        String path = "/webhooks/stripe/" + masjid.getId();
        return post(path).servletPath(path)
                .header("Stripe-Signature", signature(payload, WEBHOOK_SECRET))
                .contentType(MediaType.APPLICATION_JSON).content(payload);
    }

    private static String signature(String payload, String secret) throws Exception {
        long timestamp = System.currentTimeMillis() / 1000;
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        String signed = HexFormat.of().formatHex(
                mac.doFinal((timestamp + "." + payload).getBytes(StandardCharsets.UTF_8)));
        return "t=" + timestamp + ",v1=" + signed;
    }

    private MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder request) throws Exception {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        return request.servletPath(path)
                .header("Authorization", "Bearer " + adminToken())
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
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

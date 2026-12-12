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
import com.masjidapp.entity.MasjidRole;
import com.stripe.model.Account;
import com.stripe.model.Balance;
import com.stripe.exception.AuthenticationException;
import com.stripe.model.oauth.TokenResponse;
import com.stripe.net.ApiResource;
import com.stripe.net.OAuth;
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
import org.springframework.test.context.TestPropertySource;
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
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Each masjid takes donations on its own Stripe account: an owner pastes the
 * masjid's keys (MG-226). Stripe Connect (MG-223) keeps working for a masjid
 * already connected.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.stripe.secret-key=sk_test_platform",
        "app.stripe.publishable-key=pk_test_platform",
        "app.stripe.connect-client-id=ca_test_platform",
        "app.stripe.connect-webhook-secret=whsec_test_connect"})
class StripePerMasjidIntegrationTest {

    private static final String WEBHOOK_SECRET = "whsec_test_secret";
    private static final String CONNECT_WEBHOOK_SECRET = "whsec_test_connect";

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
    void savedKeysAreActiveAndTheSecretsAreNeverReturned() throws Exception {
        saveLegacyKeys();
        mvc.perform(admin(get("/admin/settings/stripe")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.connected").value(true))
                .andExpect(jsonPath("$.data.method").value("keys"))
                .andExpect(jsonPath("$.data.reconnectNeeded").doesNotExist())
                .andExpect(jsonPath("$.data.canManage").value(true))
                .andExpect(jsonPath("$.data.keyMode").value("test"))
                .andExpect(jsonPath("$.data.publishableKey").value("pk_test_old"))
                .andExpect(jsonPath("$.data.secretKeyLast4").value("4f2a"))
                .andExpect(jsonPath("$.data.webhookConfigured").value(true))
                .andExpect(jsonPath("$.data.webhookUrl").value(org.hamcrest.Matchers.endsWith("/webhooks/stripe/" + masjid.getId())))
                .andExpect(jsonPath("$.data.secretKey").doesNotExist())
                .andExpect(jsonPath("$.data.webhookSecret").doesNotExist());
        String body = mvc.perform(admin(get("/admin/settings/stripe"))).andReturn().getResponse().getContentAsString();
        org.assertj.core.api.Assertions.assertThat(body).doesNotContain("sk_test_0123456789abcd4f2a").doesNotContain(WEBHOOK_SECRET);
        String path = "/member/stripe/publishable-key";
        mvc.perform(get(path).servletPath(path).header("X-API-KEY", "test-member-key").header(TenantResolutionFilter.HEADER, masjid.getSlug()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publishableKey").value("pk_test_old"))
                .andExpect(jsonPath("$.data.stripeAccountId").doesNotExist());
    }

    @Test
    void keyMistakesComeBackOnTheirFieldAndNothingIsSaved() throws Exception {
        mvc.perform(admin(put("/admin/settings/stripe/keys")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publishableKey\":\"sk_test_x\",\"secretKey\":\"sk_test_x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.publishableKey").exists());
        mvc.perform(admin(put("/admin/settings/stripe/keys")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publishableKey\":\"pk_live_x\",\"secretKey\":\"sk_test_0123456789abcd\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.secretKey").exists());
        mvc.perform(admin(put("/admin/settings/stripe/keys")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publishableKey\":\"pk_test_x\",\"secretKey\":\"sk_test_0123456789abcd\",\"webhookSecret\":\"nope\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.details.webhookSecret").exists());
        // Stripe turns the secret key down (Figma 08.05).
        try (MockedStatic<Balance> balance = Mockito.mockStatic(Balance.class)) {
            balance.when(() -> Balance.retrieve(any(RequestOptions.class)))
                    .thenThrow(new AuthenticationException("Invalid API Key", "req_1", "api_key_invalid", 401));
            mvc.perform(admin(put("/admin/settings/stripe/keys")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"publishableKey\":\"pk_test_x\",\"secretKey\":\"sk_test_0123456789abcd\"}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error.details.secretKey").exists())
                    .andExpect(jsonPath("$.error.details.secretKey").value(org.hamcrest.Matchers.containsString("check it in Stripe")));
        }
        TenantContext.runAs(masjid.getId(), () -> org.assertj.core.api.Assertions.assertThat(
                settingsRepository.findByMasjidId(masjid.getId()).orElseThrow().getStripeSecretKey()).isNull());
    }

    @Test
    void savingKeysSwitchesDonationsOnAndUpdatingKeepsTheSavedSecrets() throws Exception {
        try (MockedStatic<Balance> balance = Mockito.mockStatic(Balance.class)) {
            balance.when(() -> Balance.retrieve(any(RequestOptions.class))).thenReturn(new Balance());
            mvc.perform(admin(put("/admin/settings/stripe/keys")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"publishableKey\":\" pk_test_first \",\"secretKey\":\"sk_test_0123456789abcd9aQ2\",\"webhookSecret\":\"whsec_0123456789ab7c1d\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.connected").value(true))
                    .andExpect(jsonPath("$.data.method").value("keys"))
                    .andExpect(jsonPath("$.data.keyMode").value("test"))
                    .andExpect(jsonPath("$.data.publishableKey").value("pk_test_first"))
                    .andExpect(jsonPath("$.data.secretKeyLast4").value("9aQ2"))
                    .andExpect(jsonPath("$.data.webhookSecretLast4").value("7c1d"))
                    .andExpect(jsonPath("$.data.keysUpdatedBy").isNotEmpty());
            // Only the publishable key changes: the saved secrets stay.
            mvc.perform(admin(put("/admin/settings/stripe/keys")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"publishableKey\":\"pk_test_second\",\"secretKey\":\"\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.publishableKey").value("pk_test_second"))
                    .andExpect(jsonPath("$.data.secretKeyLast4").value("9aQ2"))
                    .andExpect(jsonPath("$.data.webhookSecretLast4").value("7c1d"));
        }
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings saved = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            org.assertj.core.api.Assertions.assertThat(saved.getStripeSecretKey()).isEqualTo("sk_test_0123456789abcd9aQ2");
            org.assertj.core.api.Assertions.assertThat(saved.getStripeWebhookSecret()).isEqualTo("whsec_0123456789ab7c1d");
        });
        // Removing them switches donations off.
        mvc.perform(admin(delete("/admin/settings/stripe")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.connected").value(false))
                .andExpect(jsonPath("$.data.method").doesNotExist());
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings saved = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            org.assertj.core.api.Assertions.assertThat(saved.getStripeSecretKey()).isNull();
            org.assertj.core.api.Assertions.assertThat(saved.getStripeWebhookSecret()).isNull();
            org.assertj.core.api.Assertions.assertThat(saved.getStripePublishableKey()).isNull();
        });
    }

    @Test
    void savingKeysReplacesAConnectedAccount() throws Exception {
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings settings = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            settings.setStripeAccountId("acct_k" + masjid.getId().toString().substring(0, 8));
            settings.setStripeChargesEnabled(true);
            settingsRepository.save(settings);
        });
        try (MockedStatic<Balance> balance = Mockito.mockStatic(Balance.class);
             MockedStatic<OAuth> oauth = Mockito.mockStatic(OAuth.class)) {
            balance.when(() -> Balance.retrieve(any(RequestOptions.class))).thenReturn(new Balance());
            mvc.perform(admin(put("/admin/settings/stripe/keys")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"publishableKey\":\"pk_test_mine\",\"secretKey\":\"sk_test_0123456789abcdmine\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.method").value("keys"))
                    .andExpect(jsonPath("$.data.accountId").doesNotExist());
            oauth.verify(() -> OAuth.deauthorize(any(), any(RequestOptions.class)));
        }
    }

    @Test
    void connectingStoresOnlyTheAccountAndDeletesSavedKeys() throws Exception {
        saveLegacyKeys();
        // Unique per run: the account id may belong to one masjid only.
        String acct = "acct_" + masjid.getId().toString().replace("-", "").substring(0, 12);
        String url = objectMapper.readTree(mvc.perform(admin(post("/admin/settings/stripe/connect")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).at("/data/url").asText();
        org.assertj.core.api.Assertions.assertThat(url)
                .startsWith("https://connect.stripe.com/oauth/authorize?")
                .contains("client_id=ca_test_platform", "scope=read_write", "redirect_uri=");
        String state = java.net.URLDecoder.decode(url.replaceAll(".*[?&]state=([^&]+).*", "$1"), StandardCharsets.UTF_8);

        try (MockedStatic<OAuth> oauth = Mockito.mockStatic(OAuth.class);
             MockedStatic<Account> account = Mockito.mockStatic(Account.class)) {
            oauth.when(() -> OAuth.token(any(), any(RequestOptions.class))).thenReturn(ApiResource.GSON.fromJson(
                    "{\"stripe_user_id\":\"" + acct + "\",\"livemode\":false,\"scope\":\"read_write\"}", TokenResponse.class));
            account.when(() -> Account.retrieve(eq(acct), any(RequestOptions.class))).thenReturn(ApiResource.GSON.fromJson(
                    "{\"id\":\"" + acct + "\",\"object\":\"account\",\"charges_enabled\":true,\"business_profile\":{\"name\":\"Masjid Stripe Trust\"}}", Account.class));

            mvc.perform(admin(post("/admin/settings/stripe/connect/complete")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"ac_1\",\"state\":\"someone-elses\"}"))
                    .andExpect(status().isBadRequest());

            mvc.perform(admin(post("/admin/settings/stripe/connect/complete")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"ac_1\",\"state\":\"" + state + "\"}"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.connected").value(true))
                    .andExpect(jsonPath("$.data.method").value("connect"))
                    .andExpect(jsonPath("$.data.accountId").value(acct))
                    .andExpect(jsonPath("$.data.accountName").value("Masjid Stripe Trust"))
                    .andExpect(jsonPath("$.data.keyMode").value("test"))
                    .andExpect(jsonPath("$.data.secretKeyLast4").doesNotExist());

            // The state works once.
            mvc.perform(admin(post("/admin/settings/stripe/connect/complete")).contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"ac_1\",\"state\":\"" + state + "\"}"))
                    .andExpect(status().isBadRequest());
        }
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings saved = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            org.assertj.core.api.Assertions.assertThat(saved.getStripeAccountId()).isEqualTo(acct);
            org.assertj.core.api.Assertions.assertThat(saved.getStripeSecretKey()).isNull();
            org.assertj.core.api.Assertions.assertThat(saved.getStripeWebhookSecret()).isNull();
            org.assertj.core.api.Assertions.assertThat(saved.getStripePublishableKey()).isNull();
        });
        String path = "/member/stripe/publishable-key";
        mvc.perform(get(path).servletPath(path).header("X-API-KEY", "test-member-key").header(TenantResolutionFilter.HEADER, masjid.getSlug()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.publishableKey").value("pk_test_platform"))
                .andExpect(jsonPath("$.data.stripeAccountId").value(acct));

        try (MockedStatic<OAuth> oauth = Mockito.mockStatic(OAuth.class)) {
            mvc.perform(admin(delete("/admin/settings/stripe")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.connected").value(false))
                    .andExpect(jsonPath("$.data.method").doesNotExist());
            oauth.verify(() -> OAuth.deauthorize(any(), any(RequestOptions.class)));
        }
    }

    @Test
    void onlyOwnersChangeStripeAndBankDetails() throws Exception {
        AdminUser helper = support.createAdmin(masjid, MasjidRole.admin);
        String token = tokenFor(helper);
        mvc.perform(as(token, get("/admin/settings/stripe")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canManage").value(false));
        mvc.perform(as(token, post("/admin/settings/stripe/connect")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("OWNER_ONLY"));
        mvc.perform(as(token, delete("/admin/settings/stripe")))
                .andExpect(status().isForbidden());
        mvc.perform(as(token, put("/admin/settings/stripe/keys")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"publishableKey\":\"pk_test_x\",\"secretKey\":\"sk_test_0123456789abcd\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("OWNER_ONLY"));
        mvc.perform(as(token, post("/admin/settings/payment")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"bankAccountName\":\"Someone else\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("OWNER_ONLY"));
        // Everything else stays open to admins.
        mvc.perform(as(token, patch("/admin/settings/donations")).contentType(MediaType.APPLICATION_JSON).content("{\"anonymous\":false}"))
                .andExpect(status().isOk());
    }

    @Test
    void connectWebhookFindsTheMasjidFromTheAccount() throws Exception {
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings settings = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            settings.setStripeAccountId("acct_" + masjid.getId().toString().substring(0, 8));
            settings.setStripeChargesEnabled(true);
            settingsRepository.save(settings);
        });
        String account = "acct_" + masjid.getId().toString().substring(0, 8);

        mvc.perform(connectWebhook(intentEvent(masjid.getId(), "acct_nobody"))).andExpect(status().isOk());
        verify(webhookService, never()).handlePaymentIntentSucceeded(any());

        mvc.perform(connectWebhook(intentEvent(masjid.getId(), account))).andExpect(status().isOk());
        verify(webhookService).handlePaymentIntentSucceeded(any());

        String bad = intentEvent(masjid.getId(), account);
        mvc.perform(post(CONNECT_PATH).servletPath(CONNECT_PATH).header("Stripe-Signature", signature(bad, WEBHOOK_SECRET))
                        .contentType(MediaType.APPLICATION_JSON).content(bad))
                .andExpect(status().isBadRequest());

        String deauthorized = """
                {"id":"evt_d","object":"event","type":"account.application.deauthorized","api_version":"2024-06-20",
                 "account":"%s","data":{"object":{"id":"ca_test_platform","object":"application"}}}
                """.formatted(account);
        mvc.perform(connectWebhook(deauthorized)).andExpect(status().isOk());
        TenantContext.runAs(masjid.getId(), () -> org.assertj.core.api.Assertions.assertThat(
                settingsRepository.findByMasjidId(masjid.getId()).orElseThrow().getStripeAccountId()).isNull());
    }

    private void saveLegacyKeys() {
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings settings = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            settings.setStripePublishableKey("pk_test_old");
            settings.setStripeSecretKey("sk_test_0123456789abcd4f2a");
            settings.setStripeKeyMode("test");
            settingsRepository.save(settings);
        });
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

    @Test
    void theUnscopedWebhookAddressFrom1_0FindsTheMasjidBySigningSecret() throws Exception {
        // Real signing secrets are unique per endpoint; other tests' masjids share WEBHOOK_SECRET.
        String ownSecret = "whsec_" + UUID.randomUUID().toString().replace("-", "");
        TenantContext.runAs(masjid.getId(), () -> {
            MasjidSettings settings = settingsRepository.findByMasjidId(masjid.getId()).orElseThrow();
            settings.setStripeWebhookSecret(ownSecret);
            settingsRepository.save(settings);
        });
        String payload = intentEvent(masjid.getId());
        mvc.perform(post("/webhooks/stripe").servletPath("/webhooks/stripe")
                        .header("Stripe-Signature", signature(payload, ownSecret))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isOk());
        verify(webhookService).handlePaymentIntentSucceeded(any());
    }

    @Test
    void theUnscopedWebhookAddressRejectsASignatureNoMasjidOwns() throws Exception {
        String payload = intentEvent(masjid.getId());
        mvc.perform(post("/webhooks/stripe").servletPath("/webhooks/stripe")
                        .header("Stripe-Signature", signature(payload, "whsec_nobody"))
                        .contentType(MediaType.APPLICATION_JSON).content(payload))
                .andExpect(status().isBadRequest());
        verify(webhookService, never()).handlePaymentIntentSucceeded(any());
    }

    @Test
    void theOldRemoveKeysAddressStillRemovesTheKeys() throws Exception {
        mvc.perform(admin(delete("/admin/settings/stripe/keys")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.connected").value(false));
        TenantContext.runAs(masjid.getId(), () -> org.assertj.core.api.Assertions.assertThat(
                settingsRepository.findByMasjidId(masjid.getId()).orElseThrow().getStripeSecretKey()).isNull());
    }

    private static String intentEvent(UUID masjidId) {
        return """
                {"id":"evt_%s","object":"event","type":"payment_intent.succeeded","api_version":"2024-06-20",
                 "data":{"object":{"id":"pi_1","object":"payment_intent","status":"succeeded",
                   "metadata":{"masjidId":"%s","donationId":"%s","campaignId":"c","donationAmount":"5.00"}}}}
                """.formatted(UUID.randomUUID(), masjidId, UUID.randomUUID());
    }

    private static String intentEvent(UUID masjidId, String account) {
        return """
                {"id":"evt_%s","object":"event","type":"payment_intent.succeeded","api_version":"2024-06-20","account":"%s",
                 "data":{"object":{"id":"pi_1","object":"payment_intent","status":"succeeded",
                   "metadata":{"masjidId":"%s","donationId":"%s","campaignId":"c","donationAmount":"5.00"}}}}
                """.formatted(UUID.randomUUID(), account, masjidId, UUID.randomUUID());
    }

    private static final String CONNECT_PATH = "/webhooks/stripe/connect";

    private MockHttpServletRequestBuilder connectWebhook(String payload) throws Exception {
        return post(CONNECT_PATH).servletPath(CONNECT_PATH)
                .header("Stripe-Signature", signature(payload, CONNECT_WEBHOOK_SECRET))
                .contentType(MediaType.APPLICATION_JSON).content(payload);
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

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        String path = request.buildRequest(new org.springframework.mock.web.MockServletContext()).getRequestURI();
        return request.servletPath(path)
                .header("Authorization", "Bearer " + token)
                .header(TenantResolutionFilter.HEADER, masjid.getSlug());
    }

    private String tokenFor(AdminUser who) throws Exception {
        String body = mvc.perform(post("/admin/auth/login").servletPath("/admin/auth/login")
                        .header(TenantResolutionFilter.HEADER, masjid.getSlug())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + who.getEmail() + "\",\"password\":\"" + TenantTestSupport.PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return objectMapper.readTree(body).at("/data/accessToken").asText();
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

package com.masjidapp.service.impl;

import com.masjidapp.config.StripeConfig;
import com.masjidapp.controller.stripe.StripeWebhookController;
import com.masjidapp.dto.request.StripeKeysUpdateRequest;
import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.dto.response.StripeSettingsResponse;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.AuditLog;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.AuditLogRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.roles.MasjidRoles;
import com.masjidapp.service.StripeAccountService;
import com.masjidapp.tenant.TenantContext;
import com.stripe.exception.StripeException;
import com.stripe.model.Account;
import com.stripe.model.Balance;
import com.stripe.model.oauth.TokenResponse;
import com.stripe.net.OAuth;
import com.stripe.net.RequestOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@Slf4j
@RequiredArgsConstructor
public class StripeAccountServiceImpl implements StripeAccountService {

    static final String AUTHORIZE_URL = "https://connect.stripe.com/oauth/authorize";
    /** How long the Stripe sign-in page may take before the state stops working. */
    static final Duration STATE_VALIDITY = Duration.ofMinutes(30);
    /** Shown under a key field that is wrong (Figma 08.05). */
    static final String CHECK_IN_STRIPE = "This key doesn’t look right — check it in Stripe → Developers → API keys.";
    static final String NOT_AVAILABLE = "Connecting Stripe isn’t switched on yet. Contact support and we’ll set it up with you.";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SettingsRepository settingsRepository;
    private final StripeConfig stripeConfig;
    private final MasjidRoles roles;
    private final AuthRequestContainer auth;
    private final AuditLogRepository auditLogRepository;

    @Value("${app.links.console-url:https://admin.masjidguide.com}")
    private String consoleUrl;

    @Value("${app.links.public-api-url:https://api.masjidguide.com/api/v1}")
    private String publicApiUrl;

    private MasjidSettings settings() {
        return settingsRepository.findByMasjidId(TenantContext.requireMasjidId())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid settings not found"));
    }

    @Override
    @Transactional(readOnly = true)
    public StripeSettingsResponse getStatus() {
        return toResponse(settings(), roles.currentIsOwner());
    }

    @Override
    @Transactional
    public StripeSettingsResponse saveKeys(StripeKeysUpdateRequest request) {
        roles.requireOwner();
        MasjidSettings settings = settings();
        boolean replacing = notBlank(settings.getStripeSecretKey());
        String publishableKey = trimToNull(request.getPublishableKey());
        // An empty secret or signing secret keeps the saved one, so an owner
        // changing one key doesn't have to paste the others again.
        String secretKey = firstNonNull(trimToNull(request.getSecretKey()), settings.getStripeSecretKey());
        String webhookSecret = firstNonNull(trimToNull(request.getWebhookSecret()), settings.getStripeWebhookSecret());
        String keyMode = validateKeys(publishableKey, secretKey, webhookSecret);

        // The masjid's own keys replace a Stripe Connect account.
        forgetConnectedAccount(settings);
        settings.setStripePublishableKey(publishableKey);
        settings.setStripeSecretKey(secretKey);
        settings.setStripeWebhookSecret(webhookSecret);
        settings.setStripeKeyMode(keyMode);
        settings.setStripeKeysUpdatedAt(Instant.now());
        settings.setStripeKeysUpdatedBy(adminName());
        settingsRepository.save(settings);
        audit(settings, "STRIPE_KEYS_SAVED", Map.of("mode", keyMode, "webhookConfigured", webhookSecret != null,
                "type", "admin_change", "summary", replacing ? "Updated the Stripe keys" : "Added the Stripe keys"));
        log.info("Stripe keys saved (mode={}, webhookConfigured={})", keyMode, webhookSecret != null);
        return toResponse(settings, true);
    }

    @Override
    @Transactional
    public String startConnect() {
        roles.requireOwner();
        if (!stripeConfig.connectConfigured()) {
            throw new MARequestException(NOT_AVAILABLE);
        }
        MasjidSettings settings = settings();
        String state = newToken();
        settings.setStripeOauthStateHash(hash(state));
        settings.setStripeOauthStateExpiresAt(Instant.now().plus(STATE_VALIDITY));
        settingsRepository.save(settings);

        AdminUser me = auth.getAdminUser();
        Map<String, String> params = new LinkedHashMap<>();
        params.put("response_type", "code");
        params.put("client_id", stripeConfig.getConnectClientId());
        params.put("scope", "read_write");
        params.put("state", state);
        params.put("redirect_uri", redirectUrl());
        // Prefill Stripe's form for a new account; an existing account just signs in.
        params.put("stripe_user[country]", "GB");
        params.put("stripe_user[business_type]", "non_profit");
        params.put("stripe_user[currency]", "gbp");
        if (settings.getName() != null) params.put("stripe_user[business_name]", settings.getName());
        if (me != null && me.getEmail() != null) params.put("stripe_user[email]", me.getEmail());
        return AUTHORIZE_URL + "?" + params.entrySet().stream()
                .map(e -> enc(e.getKey()) + "=" + enc(e.getValue()))
                .collect(Collectors.joining("&"));
    }

    @Override
    @Transactional
    public StripeSettingsResponse completeConnect(String code, String state) {
        roles.requireOwner();
        if (!stripeConfig.connectConfigured()) {
            throw new MARequestException(NOT_AVAILABLE);
        }
        MasjidSettings settings = settings();
        boolean stateOk = state != null && settings.getStripeOauthStateHash() != null
                && MessageDigest.isEqual(hash(state).getBytes(StandardCharsets.UTF_8),
                settings.getStripeOauthStateHash().getBytes(StandardCharsets.UTF_8))
                && settings.getStripeOauthStateExpiresAt() != null
                && Instant.now().isBefore(settings.getStripeOauthStateExpiresAt());
        if (!stateOk) {
            throw new MARequestException("This Stripe link has expired or was for another masjid. Press Connect with Stripe again.");
        }
        settings.setStripeOauthStateHash(null);
        settings.setStripeOauthStateExpiresAt(null);

        TokenResponse token;
        try {
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("grant_type", "authorization_code");
            params.put("code", code);
            token = OAuth.token(params, platformOptions());
        } catch (StripeException e) {
            log.warn("Stripe Connect code exchange failed: {}", e.getCode());
            throw new MARequestException("Stripe didn’t confirm the connection. Press Connect with Stripe again.");
        }
        String accountId = token.getStripeUserId();
        if (accountId == null) {
            throw new MARequestException("Stripe didn’t confirm the connection. Press Connect with Stripe again.");
        }

        settings.setStripeAccountId(accountId);
        settings.setStripeKeyMode(Boolean.TRUE.equals(token.getLivemode()) ? "live" : "test");
        refreshAccount(settings);
        // Stripe Connect replaces pasted keys: delete them for good.
        clearKeys(settings);
        settings.setStripeKeysUpdatedAt(Instant.now());
        settings.setStripeKeysUpdatedBy(adminName());
        try {
            settingsRepository.saveAndFlush(settings);
        } catch (DataIntegrityViolationException e) {
            throw new MARequestException("That Stripe account is already connected to another masjid. Use the masjid’s own Stripe account.");
        }
        audit(settings, "STRIPE_CONNECTED", Map.of("accountId", accountId, "mode", settings.getStripeKeyMode(),
                "type", "admin_change", "summary", "Connected Stripe"));
        log.info("Stripe account {} connected (mode={})", accountId, settings.getStripeKeyMode());
        return toResponse(settings, true);
    }

    @Override
    @Transactional
    public StripeSettingsResponse disconnect() {
        roles.requireOwner();
        MasjidSettings settings = settings();
        String accountId = settings.getStripeAccountId();
        boolean hadKeys = notBlank(settings.getStripeSecretKey());
        forgetConnectedAccount(settings);
        clearKeys(settings);
        settings.setStripeKeysUpdatedAt(Instant.now());
        settings.setStripeKeysUpdatedBy(adminName());
        settingsRepository.save(settings);
        String summary = hadKeys ? "Removed the Stripe keys" : "Disconnected Stripe";
        audit(settings, hadKeys ? "STRIPE_KEYS_REMOVED" : "STRIPE_DISCONNECTED", accountId == null
                ? Map.of("type", "admin_change", "summary", summary)
                : Map.of("accountId", accountId, "type", "admin_change", "summary", summary));
        log.info("Stripe removed — donations off until an owner adds keys again");
        return toResponse(settings, true);
    }

    @Override
    @Transactional(readOnly = true)
    public ClientConfig clientConfig() {
        StripeAccess access = access().orElseThrow(
                () -> new MARequestException("Stripe is not configured for this masjid yet"));
        return new ClientConfig(access.publishableKey(), access.stripeAccountId());
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StripeAccess> access() {
        return settingsRepository.findByMasjidId(TenantContext.requireMasjidId()).flatMap(this::access);
    }

    @Override
    public Optional<StripeAccess> access(MasjidSettings settings) {
        if (settings.getStripeAccountId() != null) {
            if (!stripeConfig.connectConfigured() || !settings.isStripeChargesEnabled()) {
                return Optional.empty();
            }
            return Optional.of(new StripeAccess(stripeConfig.getSecretKey(), settings.getStripeAccountId(),
                    stripeConfig.getPublishableKey()));
        }
        if (notBlank(settings.getStripeSecretKey()) && notBlank(settings.getStripePublishableKey())) {
            return Optional.of(new StripeAccess(settings.getStripeSecretKey(), null, settings.getStripePublishableKey()));
        }
        return Optional.empty();
    }

    @Override
    @Transactional
    public void accountDeauthorized() {
        MasjidSettings settings = settings();
        String accountId = settings.getStripeAccountId();
        clearAccount(settings);
        settings.setStripeKeysUpdatedAt(Instant.now());
        settings.setStripeKeysUpdatedBy("Stripe");
        settingsRepository.save(settings);
        audit(settings, "STRIPE_DISCONNECTED", accountId == null
                ? Map.of("by", "stripe", "type", "admin_change", "summary", "Stripe account disconnected in Stripe")
                : Map.of("accountId", accountId, "by", "stripe", "type", "admin_change", "summary", "Stripe account disconnected in Stripe"));
        log.info("Stripe account {} disconnected from Stripe's side", accountId);
    }

    @Override
    @Transactional
    public void accountUpdated(boolean chargesEnabled, String accountName) {
        MasjidSettings settings = settings();
        settings.setStripeChargesEnabled(chargesEnabled);
        if (accountName != null) settings.setStripeAccountName(trim(accountName, 150));
        settingsRepository.save(settings);
    }

    // ── Helpers ──

    /** Reads whether the account can take payments yet, and its name. Best effort. */
    private void refreshAccount(MasjidSettings settings) {
        settings.setStripeChargesEnabled(true);
        try {
            Account account = Account.retrieve(settings.getStripeAccountId(), platformOptions());
            settings.setStripeChargesEnabled(Boolean.TRUE.equals(account.getChargesEnabled()));
            String name = account.getBusinessProfile() != null ? account.getBusinessProfile().getName() : null;
            if (name == null && account.getSettings() != null && account.getSettings().getDashboard() != null) {
                name = account.getSettings().getDashboard().getDisplayName();
            }
            settings.setStripeAccountName(trim(name, 150));
        } catch (StripeException | RuntimeException e) {
            log.warn("Could not read Stripe account {}: {}", settings.getStripeAccountId(), e.getMessage());
        }
    }

    private static void clearAccount(MasjidSettings s) {
        s.setStripeAccountId(null);
        s.setStripeAccountName(null);
        s.setStripeChargesEnabled(false);
        s.setStripeKeyMode(null);
        s.setStripeOauthStateHash(null);
        s.setStripeOauthStateExpiresAt(null);
    }

    /** Disconnects a Stripe Connect account from the platform (best effort) and forgets it here. */
    private void forgetConnectedAccount(MasjidSettings settings) {
        String accountId = settings.getStripeAccountId();
        if (accountId == null) return;
        if (stripeConfig.connectConfigured()) {
            try {
                Map<String, Object> params = new LinkedHashMap<>();
                params.put("client_id", stripeConfig.getConnectClientId());
                params.put("stripe_user_id", accountId);
                OAuth.deauthorize(params, platformOptions());
            } catch (StripeException e) {
                // Already disconnected from Stripe's side: still forget it here.
                log.warn("Stripe deauthorize for {} failed ({}); removing it anyway", accountId, e.getCode());
            }
        }
        clearAccount(settings);
    }

    /**
     * Checks the keys and answers with their mode ("live" or "test"). Throws on
     * the field that is wrong, with a message an owner can act on.
     */
    private String validateKeys(String publishableKey, String secretKey, String webhookSecret) {
        if (publishableKey == null) {
            throw MARequestException.forField("publishableKey", "Paste the publishable key from Stripe → Developers → API keys.");
        }
        if (!publishableKey.startsWith("pk_")) {
            throw MARequestException.forField("publishableKey", "A publishable key starts with pk_. " + CHECK_IN_STRIPE);
        }
        if (secretKey == null) {
            throw MARequestException.forField("secretKey", "Paste the secret key from Stripe → Developers → API keys.");
        }
        if (!(secretKey.startsWith("sk_") || secretKey.startsWith("rk_"))) {
            throw MARequestException.forField("secretKey", "A secret key starts with sk_. " + CHECK_IN_STRIPE);
        }
        if (webhookSecret != null && !webhookSecret.startsWith("whsec_")) {
            throw MARequestException.forField("webhookSecret",
                    "A signing secret starts with whsec_. Find it in Stripe → Developers → Webhooks → your endpoint.");
        }
        String pubMode = modeOf(publishableKey);
        String secMode = modeOf(secretKey);
        if (pubMode != null && secMode != null && !pubMode.equals(secMode)) {
            throw MARequestException.forField("secretKey",
                    "This is a " + secMode + " key but the publishable key is a " + pubMode + " key. Use two keys from the same mode.");
        }
        // Prove the secret key works before donations rely on it.
        try {
            Balance.retrieve(RequestOptions.builder().setApiKey(secretKey).build());
        } catch (StripeException e) {
            // Never log the key or Stripe's message (it can echo the key).
            log.info("Stripe rejected the secret key ({})", e.getCode());
            throw MARequestException.forField("secretKey", CHECK_IN_STRIPE);
        }
        return secMode != null ? secMode : pubMode != null ? pubMode : "live";
    }

    private static String modeOf(String key) {
        if (key.contains("_live_")) return "live";
        if (key.contains("_test_")) return "test";
        return null;
    }

    private static String last4(String secret) {
        return secret == null || secret.length() < 12 ? null : secret.substring(secret.length() - 4);
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }

    private static String firstNonNull(String a, String b) {
        return a != null ? a : b;
    }

    private static void clearKeys(MasjidSettings s) {
        s.setStripePublishableKey(null);
        s.setStripeSecretKey(null);
        s.setStripeWebhookSecret(null);
    }

    private StripeSettingsResponse toResponse(MasjidSettings s, boolean canManage) {
        boolean connect = s.getStripeAccountId() != null;
        boolean keys = !connect && notBlank(s.getStripeSecretKey());
        return StripeSettingsResponse.builder()
                .connected(access(s).isPresent())
                .method(connect ? "connect" : keys ? "keys" : null)
                .accountId(s.getStripeAccountId())
                .accountName(s.getStripeAccountName())
                .chargesEnabled(connect ? s.isStripeChargesEnabled() : keys)
                .keyMode(connect || keys ? s.getStripeKeyMode() : null)
                .publishableKey(keys ? s.getStripePublishableKey() : null)
                .webhookConfigured(keys && notBlank(s.getStripeWebhookSecret()))
                .secretKeyLast4(keys ? last4(s.getStripeSecretKey()) : null)
                .webhookSecretLast4(keys ? last4(s.getStripeWebhookSecret()) : null)
                .webhookUrl(publicApiUrl.replaceAll("/+$", "") + "/webhooks/stripe/" + s.getMasjidId())
                .webhookEvents(StripeWebhookController.EVENTS)
                .connectAvailable(stripeConfig.connectConfigured())
                .canManage(canManage)
                .keysUpdatedAt(s.getStripeKeysUpdatedAt())
                .keysUpdatedBy(s.getStripeKeysUpdatedBy())
                .build();
    }

    private RequestOptions platformOptions() {
        return RequestOptions.builder().setApiKey(stripeConfig.getSecretKey()).build();
    }

    private String redirectUrl() {
        String configured = stripeConfig.getConnectRedirectUrl();
        return notBlank(configured) ? configured : consoleUrl.replaceAll("/+$", "") + "/stripe/callback";
    }

    private String adminName() {
        AdminUser me = auth.getAdminUser();
        if (me == null) return null;
        return me.getFullName() != null && !me.getFullName().isBlank() ? me.getFullName() : me.getEmail();
    }

    private void audit(MasjidSettings settings, String action, Map<String, Object> values) {
        auditLogRepository.save(AuditLog.builder()
                .masjidId(TenantContext.requireMasjidId())
                .user(auth.getAdminUser())
                .action(action)
                .entityType("stripe")
                .entityId(settings.getId())
                .newValues(values)
                .build());
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }

    private static String trim(String s, int max) {
        if (s == null) return null;
        String t = s.trim();
        return t.length() > max ? t.substring(0, max) : t;
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

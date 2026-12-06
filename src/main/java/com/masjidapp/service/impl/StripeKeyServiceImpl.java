package com.masjidapp.service.impl;

import com.masjidapp.controller.stripe.StripeWebhookController;
import org.springframework.beans.factory.annotation.Value;

import com.masjidapp.dto.request.StripeKeysUpdateRequest;
import com.masjidapp.dto.response.StripeSettingsResponse;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.security.SecurityUtil;
import com.masjidapp.tenant.TenantContext;
import com.masjidapp.service.StripeKeyService;
import com.stripe.exception.StripeException;
import com.stripe.model.Balance;
import com.stripe.net.RequestOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@Slf4j
@RequiredArgsConstructor
public class StripeKeyServiceImpl implements StripeKeyService {

    private final SettingsRepository settingsRepository;
    private final AdminUserRepository adminUserRepository;
    private final SecurityUtil securityUtil;

    /** Shown under a key field that is wrong. */
    static final String CHECK_IN_STRIPE = "This key doesn’t look right — check it in Stripe → Developers → API keys.";

    private MasjidSettings getSettings() {
        return settingsRepository.findByMasjidId(TenantContext.requireMasjidId())
                .orElseThrow(() -> new ResourceNotFoundException("Masjid settings not found"));
    }

    @Value("${app.links.public-api-url:https://api.masjidguide.com/api/v1}")
    private String publicApiUrl;

    @Override
    @Transactional(readOnly = true)
    public StripeKeyCheck checkKeys(StripeKeysUpdateRequest request) {
        return new StripeKeyCheck(true, validate(withSaved(request, getSettings())));
    }

    @Override
    @Transactional
    public StripeSettingsResponse saveKeys(StripeKeysUpdateRequest request) {
        MasjidSettings settings = getSettings();
        StripeKeysUpdateRequest keys = withSaved(request, settings);
        String keyMode = validate(keys);

        settings.setStripePublishableKey(trimToNull(keys.getPublishableKey()));
        settings.setStripeSecretKey(trimToNull(keys.getSecretKey()));
        settings.setStripeWebhookSecret(trimToNull(keys.getWebhookSecret()));
        settings.setStripeKeyMode(keyMode);
        settings.setStripeKeysUpdatedAt(Instant.now());
        settings.setStripeKeysUpdatedBy(currentAdminName());
        settingsRepository.save(settings);

        log.info("Stripe keys updated (mode={}, webhookConfigured={})",
                settings.getStripeKeyMode(), settings.getStripeWebhookSecret() != null);
        return toResponse(settings);
    }

    /**
     * An empty secret or webhook secret keeps the saved one, so an admin
     * updating one key doesn't have to paste the others again.
     */
    private static StripeKeysUpdateRequest withSaved(StripeKeysUpdateRequest request, MasjidSettings settings) {
        StripeKeysUpdateRequest keys = new StripeKeysUpdateRequest();
        keys.setPublishableKey(request.getPublishableKey());
        keys.setSecretKey(trimToNull(request.getSecretKey()) != null ? request.getSecretKey() : settings.getStripeSecretKey());
        keys.setWebhookSecret(trimToNull(request.getWebhookSecret()) != null ? request.getWebhookSecret() : settings.getStripeWebhookSecret());
        return keys;
    }

    private String currentAdminName() {
        String email = securityUtil.getUserName();
        if (email == null) return null;
        return adminUserRepository.findByEmail(email)
                .map(a -> a.getFullName() != null && !a.getFullName().isBlank() ? a.getFullName() : a.getEmail())
                .orElse(null);
    }

    @Override
    @Transactional(readOnly = true)
    public StripeSettingsResponse getStatus() {
        return toResponse(getSettings());
    }

    @Override
    @Transactional
    public void clearKeys() {
        MasjidSettings settings = getSettings();
        settings.setStripePublishableKey(null);
        settings.setStripeSecretKey(null);
        settings.setStripeWebhookSecret(null);
        settings.setStripeKeyMode(null);
        settings.setStripeKeysUpdatedAt(Instant.now());
        settings.setStripeKeysUpdatedBy(currentAdminName());
        settingsRepository.save(settings);
        log.info("Stripe keys cleared — donations disabled until reconnected");
    }

    @Override
    @Transactional(readOnly = true)
    public String getPublishableKey() {
        String key = getSettings().getStripePublishableKey();
        if (key == null) {
            throw new MARequestException("Stripe is not configured for this masjid yet");
        }
        return key;
    }

    /** Checks the keys and answers with their mode; throws with a message an admin can act on. */
    private String validate(StripeKeysUpdateRequest request) {
        String publishableKey = trimToNull(request.getPublishableKey());
        String secretKey = trimToNull(request.getSecretKey());
        String webhookSecret = trimToNull(request.getWebhookSecret());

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
            throw MARequestException.forField("webhookSecret", "A signing secret starts with whsec_. Find it in Stripe → Developers → Webhooks → your endpoint.");
        }

        String pubMode = modeOf(publishableKey);
        String secMode = modeOf(secretKey);
        if (pubMode != null && secMode != null && !pubMode.equals(secMode)) {
            throw MARequestException.forField("secretKey",
                    "This is a " + secMode + " key but the publishable key is a " + pubMode + " key. Use two keys from the same mode.");
        }

        // Prove the secret key actually works.
        verifySecretKey(secretKey);
        return secMode != null ? secMode : pubMode;
    }


    private void verifySecretKey(String secretKey) {
        try {
            RequestOptions options = RequestOptions.builder().setApiKey(secretKey).build();
            Balance.retrieve(options);
        } catch (StripeException e) {
            // Do not log the key or the raw exception detail (may echo the key).
            throw MARequestException.forField("secretKey", CHECK_IN_STRIPE);
        }
    }

    private StripeSettingsResponse toResponse(MasjidSettings settings) {
        return StripeSettingsResponse.builder()
                .connected(settings.getStripeSecretKey() != null)
                .publishableKey(settings.getStripePublishableKey())
                .keyMode(settings.getStripeKeyMode())
                .webhookConfigured(settings.getStripeWebhookSecret() != null)
                .keysUpdatedAt(settings.getStripeKeysUpdatedAt())
                .keysUpdatedBy(settings.getStripeKeysUpdatedBy())
                .secretKeyLast4(last4(settings.getStripeSecretKey()))
                .webhookSecretLast4(last4(settings.getStripeWebhookSecret()))
                .webhookUrl(stripTrailingSlash(publicApiUrl) + "/webhooks/stripe/" + settings.getMasjidId())
                .webhookEvents(StripeWebhookController.EVENTS)
                .build();
    }

    private static String last4(String secret) {
        return secret == null || secret.length() < 12 ? null : secret.substring(secret.length() - 4);
    }

    private static String modeOf(String key) {
        if (key.contains("_live_")) return "live";
        if (key.contains("_test_")) return "test";
        return null;
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String trimToNull(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t;
    }
}
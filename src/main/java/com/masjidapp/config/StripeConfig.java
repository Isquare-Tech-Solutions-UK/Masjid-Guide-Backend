package com.masjidapp.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.math.BigDecimal;

@Configuration
@ConfigurationProperties(prefix = "app.stripe")
@Getter
@Setter
public class StripeConfig {

    // Estimate of Stripe's own processing fee, used to gross up the charge so the
    // charity always receives the full donation amount. This is NOT a platform fee.
    // Default: UK card rate — 1.5% + £0.20. The actual fee is reconciled after the
    // charge settles (see StripeWebhookServiceImpl#fetchAndStoreActualFee).
    private BigDecimal feePercent = new BigDecimal("0.015");
    private BigDecimal feeFixed = new BigDecimal("0.20");

    // ── Stripe Connect (MG-223) ──
    // Masjids connect their own Standard Stripe account to the Masjid Guide
    // platform; donations are direct charges on that account. We keep only the
    // account id, never a masjid's keys.

    /** The platform's secret key (STRIPE_SECRET_KEY). Connect is off without it. */
    private String secretKey;

    /** The platform's publishable key (STRIPE_PUBLISHABLE_KEY), used with the masjid's account id. */
    private String publishableKey;

    /** The platform's Connect client id, ca_... (STRIPE_CONNECT_CLIENT_ID). */
    private String connectClientId;

    /** Signing secret of the platform's Connect webhook endpoint (STRIPE_CONNECT_WEBHOOK_SECRET). */
    private String connectWebhookSecret;

    /**
     * Where Stripe sends the admin back after connecting; must be listed in the
     * platform's Connect OAuth settings. Defaults to {console-url}/stripe/callback.
     */
    private String connectRedirectUrl;

    /** Connect can be offered: the platform keys and client id are set. */
    public boolean connectConfigured() {
        return hasText(secretKey) && hasText(publishableKey) && hasText(connectClientId);
    }

    private static boolean hasText(String s) {
        return s != null && !s.isBlank();
    }
}

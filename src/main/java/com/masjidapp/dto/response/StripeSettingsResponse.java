package com.masjidapp.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.List;

/**
 * Admin-facing view of the charity's Stripe connection. Deliberately excludes the
 * secret key and webhook signing secret — those are write-only and never returned.
 */
@Data
@Builder
@Schema(description = "Status of the charity's direct Stripe connection")
public class StripeSettingsResponse {

    @Schema(description = "Whether a secret key is configured and donations can be taken")
    private boolean connected;

    @Schema(description = "The publishable key (safe to expose)")
    private String publishableKey;

    @Schema(description = "'test' or 'live', derived from the key prefix")
    private String keyMode;

    @Schema(description = "Whether a webhook signing secret is configured")
    private boolean webhookConfigured;

    @Schema(description = "When the keys were last updated")
    private Instant keysUpdatedAt;

    @Schema(description = "Name of the admin who last saved or removed the keys")
    private String keysUpdatedBy;

    @Schema(description = "Last four characters of the saved secret key, to show it masked")
    private String secretKeyLast4;

    @Schema(description = "Last four characters of the saved webhook signing secret")
    private String webhookSecretLast4;

    @Schema(description = "The URL to add as a webhook endpoint in the masjid's Stripe dashboard")
    private String webhookUrl;

    @Schema(description = "The events to select for that endpoint")
    private List<String> webhookEvents;
}
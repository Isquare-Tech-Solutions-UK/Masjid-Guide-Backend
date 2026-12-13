package com.masjidapp.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.Instant;
import java.util.List;

/**
 * Admin-facing view of the masjid's Stripe set-up (MG-226). The masjid pastes
 * its own Stripe keys; the secret key and webhook signing secret are never
 * returned, only their last four characters.
 */
@Data
@Builder
@Schema(description = "Status of the masjid's Stripe set-up")
public class StripeSettingsResponse {

    @Schema(description = "Donations can be taken: keys are saved (or a Stripe account is connected)")
    private boolean connected;

    @Schema(description = "keys (the masjid's own pasted keys), connect (Stripe Connect) or null (not set up)")
    private String method;

    @Schema(description = "Stripe Connect only: the connected Stripe account id, acct_...")
    private String accountId;

    @Schema(description = "Stripe Connect only: the connected account's business name in Stripe")
    private String accountName;

    @Schema(description = "False while Stripe still needs details from the masjid before it can take payments")
    private boolean chargesEnabled;

    @Schema(description = "'test' or 'live'")
    private String keyMode;

    @Schema(description = "The saved publishable key (public)")
    private String publishableKey;

    @Schema(description = "A webhook signing secret is saved, so finished donations are confirmed")
    private boolean webhookConfigured;

    @Schema(description = "Last four characters of the saved secret key, to show it masked")
    private String secretKeyLast4;

    @Schema(description = "Last four characters of the saved webhook signing secret, to show it masked")
    private String webhookSecretLast4;

    @Schema(description = "The address to add in Stripe → Developers → Webhooks for this masjid")
    private String webhookUrl;

    @Schema(description = "The events to send to webhookUrl")
    private List<String> webhookEvents;

    @Schema(description = "Stripe Connect is set up on this server (platform keys and client id)")
    private boolean connectAvailable;

    @Schema(description = "The signed-in admin may save, update or remove the keys (any admin of the masjid)")
    private boolean canManage;

    @Schema(description = "When the keys were last saved or removed")
    private Instant keysUpdatedAt;

    @Schema(description = "Name of the admin who last saved or removed the keys")
    private String keysUpdatedBy;
}

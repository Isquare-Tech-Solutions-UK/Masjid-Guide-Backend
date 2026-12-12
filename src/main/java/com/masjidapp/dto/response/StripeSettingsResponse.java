package com.masjidapp.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

import java.time.Instant;

/**
 * Admin-facing view of the masjid's Stripe connection (MG-223). Holds no keys:
 * a connected masjid has none stored, and saved legacy keys are never returned.
 */
@Data
@Builder
@Schema(description = "Status of the masjid's Stripe connection")
public class StripeSettingsResponse {

    @Schema(description = "Donations can be taken: a Stripe account is connected (or legacy keys are still saved)")
    private boolean connected;

    @Schema(description = "connect (Stripe Connect), keys (legacy pasted keys, reconnect needed) or null (not set up)")
    private String method;

    @Schema(description = "The connected Stripe account id, acct_...")
    private String accountId;

    @Schema(description = "The connected account's business name in Stripe")
    private String accountName;

    @Schema(description = "False while Stripe still needs details from the masjid before it can take payments")
    private boolean chargesEnabled;

    @Schema(description = "'test' or 'live'")
    private String keyMode;

    @Schema(description = "Legacy keys are saved: an owner should connect with Stripe, which deletes them")
    private boolean reconnectNeeded;

    @Schema(description = "Stripe Connect is set up on this server (platform keys and client id)")
    private boolean connectAvailable;

    @Schema(description = "The signed-in admin may connect or disconnect (owners only)")
    private boolean canManage;

    @Schema(description = "When Stripe was last connected or disconnected")
    private Instant keysUpdatedAt;

    @Schema(description = "Name of the admin who last connected or disconnected Stripe")
    private String keysUpdatedBy;
}

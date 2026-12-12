package com.masjidapp.service;

import com.masjidapp.dto.request.StripeKeysUpdateRequest;
import com.masjidapp.dto.response.StripeSettingsResponse;
import com.masjidapp.entity.MasjidSettings;
import com.stripe.net.RequestOptions;

import java.util.Optional;

/**
 * The masjid's Stripe set-up. The owner pastes the masjid's own Stripe keys
 * (MG-226); the secret key and webhook signing secret are stored encrypted.
 * Stripe Connect (MG-223) still works here for a masjid already connected, but
 * the dashboard no longer offers it.
 */
public interface StripeAccountService {

    /** Admin-facing status. Never includes the secret key or signing secret. */
    StripeSettingsResponse getStatus();

    /**
     * Owners only: saves the masjid's own Stripe keys after checking them with
     * Stripe. An empty secret key or signing secret keeps the saved one.
     * Replaces a Stripe Connect account, if there was one.
     */
    StripeSettingsResponse saveKeys(StripeKeysUpdateRequest request);

    /** Owners only: the Stripe page to send the admin to, with a one-time state for this masjid. */
    String startConnect();

    /** Owners only: finishes the connection with the code Stripe sent back, and deletes any saved keys. */
    StripeSettingsResponse completeConnect(String code, String state);

    /** Owners only: removes the saved keys (and any connected account). Donations stop. */
    StripeSettingsResponse disconnect();

    /** What the app and website need to show Stripe's payment form. */
    ClientConfig clientConfig();

    /** How to call Stripe for the current masjid, or empty when it can't take donations. */
    Optional<StripeAccess> access();

    /** Same, for settings already loaded. */
    Optional<StripeAccess> access(MasjidSettings settings);

    /** Stripe says the account was disconnected or changed (Connect webhook, current masjid). */
    void accountDeauthorized();

    void accountUpdated(boolean chargesEnabled, String accountName);

    /**
     * @param publishableKey  the key to start Stripe with
     * @param stripeAccountId the masjid's connected account, to pass as stripeAccount; null for legacy keys
     */
    record ClientConfig(String publishableKey, String stripeAccountId) {
    }

    /**
     * Credentials for one masjid: the platform key acting on the connected account,
     * or (legacy) the masjid's own saved secret key.
     */
    record StripeAccess(String apiKey, String stripeAccountId, String publishableKey) {

        public RequestOptions.RequestOptionsBuilder options() {
            RequestOptions.RequestOptionsBuilder builder = RequestOptions.builder().setApiKey(apiKey);
            if (stripeAccountId != null) {
                builder.setStripeAccount(stripeAccountId);
            }
            return builder;
        }

        public boolean connected() {
            return stripeAccountId != null;
        }

        @Override
        public String toString() {
            return "StripeAccess[account=" + stripeAccountId + "]";
        }
    }
}

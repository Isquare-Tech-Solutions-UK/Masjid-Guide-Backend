package com.masjidapp.controller.stripe;

import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.dto.request.StripeKeysUpdateRequest;
import com.masjidapp.dto.response.StripeSettingsResponse;
import com.masjidapp.service.StripeAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Donations & bank: the masjid's own Stripe keys (MG-226), or a Stripe Connect
 * account from before. Any admin of the masjid may set them up.
 */
@RestController
@RequestMapping("/admin/settings/stripe")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Stripe Settings", description = "The masjid's own Stripe keys, to take donations")
@SecurityRequirement(name = "bearerAuth")
public class AdminStripeSettingsController {

    private final StripeAccountService stripeAccountService;

    public record CompleteRequest(@NotBlank(message = "Missing code from Stripe") String code,
                                  @NotBlank(message = "Missing state from Stripe") String state) {
    }

    @GetMapping
    @Operation(summary = "Get Stripe connection status",
            description = "Whether donations can be taken. method is keys (the masjid's own pasted keys), connect "
                    + "(Stripe Connect) or null. canManage is true for every admin. The secret key and signing secret are "
                    + "never returned, only their last four characters.")
    public ResponseEntity<ApiResponse<StripeSettingsResponse>> status() {
        return ResponseEntity.ok(ApiResponse.success(stripeAccountService.getStatus()));
    }

    @PutMapping("/keys")
    @Operation(summary = "Save the masjid's Stripe keys",
            description = "Any admin of the masjid. Checks the keys (pk_/sk_/whsec_, same mode) and that Stripe "
                    + "accepts the secret key; a wrong key comes back on its field. An empty secretKey or webhookSecret "
                    + "keeps the saved one. Donations switch on as soon as the keys are saved.")
    public ResponseEntity<ApiResponse<StripeSettingsResponse>> saveKeys(@RequestBody StripeKeysUpdateRequest body) {
        log.info("PUT /admin/settings/stripe/keys");
        return ResponseEntity.ok(ApiResponse.success(stripeAccountService.saveKeys(body)));
    }

    @PostMapping("/connect")
    @Operation(summary = "Start connecting Stripe",
            description = "Any admin. Returns the Stripe page to open (url). Stripe sends the admin back to "
                    + "{console}/stripe/callback with code and state, which go to POST /connect/complete.")
    public ResponseEntity<ApiResponse<Map<String, String>>> connect() {
        return ResponseEntity.ok(ApiResponse.success(Map.of("url", stripeAccountService.startConnect())));
    }

    @PostMapping("/connect/complete")
    @Operation(summary = "Finish connecting Stripe",
            description = "Any admin. Exchanges Stripe's code for the account id, stores only that, and deletes any "
                    + "keys saved before Stripe Connect.")
    public ResponseEntity<ApiResponse<StripeSettingsResponse>> complete(@Valid @RequestBody CompleteRequest body) {
        log.info("POST /admin/settings/stripe/connect/complete");
        return ResponseEntity.ok(ApiResponse.success(stripeAccountService.completeConnect(body.code(), body.state())));
    }

    @DeleteMapping({"", "/keys"})
    @Operation(summary = "Remove the Stripe keys",
            description = "Any admin. Deletes the saved keys (and disconnects a Stripe Connect account, if any). "
                    + "Donations stop until an admin adds keys again. DELETE /keys is the 1.0 address, kept so "
                    + "an admin dashboard from before the release keeps working.")
    public ResponseEntity<ApiResponse<StripeSettingsResponse>> disconnect() {
        return ResponseEntity.ok(ApiResponse.success(stripeAccountService.disconnect()));
    }
}

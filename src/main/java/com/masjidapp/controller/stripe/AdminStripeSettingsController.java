package com.masjidapp.controller.stripe;

import com.masjidapp.dto.response.ApiResponse;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * Donations & bank: the masjid's own Stripe account, connected with Stripe
 * Connect (MG-223). No endpoint takes Stripe keys any more. Connecting and
 * disconnecting are for owners only (403 OWNER_ONLY).
 */
@RestController
@RequestMapping("/admin/settings/stripe")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Stripe Settings", description = "Connect the masjid's own Stripe account to take donations")
@SecurityRequirement(name = "bearerAuth")
public class AdminStripeSettingsController {

    private final StripeAccountService stripeAccountService;

    public record CompleteRequest(@NotBlank(message = "Missing code from Stripe") String code,
                                  @NotBlank(message = "Missing state from Stripe") String state) {
    }

    @GetMapping
    @Operation(summary = "Get Stripe connection status",
            description = "Whether a Stripe account is connected and can take donations. method is connect, keys "
                    + "(saved before Stripe Connect: reconnectNeeded) or null. canManage is true for owners. No keys are returned.")
    public ResponseEntity<ApiResponse<StripeSettingsResponse>> status() {
        return ResponseEntity.ok(ApiResponse.success(stripeAccountService.getStatus()));
    }

    @PostMapping("/connect")
    @Operation(summary = "Start connecting Stripe",
            description = "Owners only. Returns the Stripe page to open (url). Stripe sends the admin back to "
                    + "{console}/stripe/callback with code and state, which go to POST /connect/complete.")
    public ResponseEntity<ApiResponse<Map<String, String>>> connect() {
        return ResponseEntity.ok(ApiResponse.success(Map.of("url", stripeAccountService.startConnect())));
    }

    @PostMapping("/connect/complete")
    @Operation(summary = "Finish connecting Stripe",
            description = "Owners only. Exchanges Stripe's code for the account id, stores only that, and deletes any "
                    + "keys saved before Stripe Connect.")
    public ResponseEntity<ApiResponse<StripeSettingsResponse>> complete(@Valid @RequestBody CompleteRequest body) {
        log.info("POST /admin/settings/stripe/connect/complete");
        return ResponseEntity.ok(ApiResponse.success(stripeAccountService.completeConnect(body.code(), body.state())));
    }

    @DeleteMapping
    @Operation(summary = "Disconnect Stripe",
            description = "Owners only. Disconnects the account from Masjid Guide and deletes any saved keys. "
                    + "Donations stop until an owner connects again.")
    public ResponseEntity<ApiResponse<StripeSettingsResponse>> disconnect() {
        return ResponseEntity.ok(ApiResponse.success(stripeAccountService.disconnect()));
    }
}

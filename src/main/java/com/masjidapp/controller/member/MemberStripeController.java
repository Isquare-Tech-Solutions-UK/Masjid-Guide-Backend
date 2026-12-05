package com.masjidapp.controller.member;

import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.service.StripeKeyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/member/stripe")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Member Stripe", description = "Stripe configuration for the mobile app")
@SecurityRequirement(name = "apiKeyAuth")
public class MemberStripeController {

    private final StripeKeyService stripeKeyService;
    private final com.masjidapp.service.SettingsService settingsService;
    private final com.masjidapp.config.StripeConfig stripeConfig;

    @GetMapping("/publishable-key")
    @Operation(
            summary = "Get Stripe publishable key",
            description = "Returns the charity's Stripe publishable key so the mobile app can initialise "
                    + "the Stripe SDK and present the Payment Sheet."
    )
    public ResponseEntity<ApiResponse<Map<String, String>>> getPublishableKey() {
        return ResponseEntity.ok(ApiResponse.success(
                Map.of("publishableKey", stripeKeyService.getPublishableKey())));
    }

    @GetMapping("/donation-options")
    @Operation(summary = "Get donation options",
            description = "Whether donors may cover the fee or give anonymously, and whether campaigns show recent donors. "
                    + "feePercent and feeFixed let the app show the cover-the-fee amount before checkout: "
                    + "fee = (amount + feeFixed) / (1 - feePercent) - amount, rounded to the penny.")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDonationOptions() {
        com.masjidapp.dto.settings.DonationOptions options = settingsService.getDonationOptions();
        Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("coverFee", options.getCoverFee());
        data.put("anonymous", options.getAnonymous());
        data.put("recentDonors", options.getRecentDonors());
        data.put("feePercent", stripeConfig.getFeePercent());
        data.put("feeFixed", stripeConfig.getFeeFixed());
        return ResponseEntity.ok(ApiResponse.success(data));
    }
}

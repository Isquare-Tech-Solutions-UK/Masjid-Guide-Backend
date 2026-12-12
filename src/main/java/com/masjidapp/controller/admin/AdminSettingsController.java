package com.masjidapp.controller.admin;

import com.masjidapp.dto.request.UpdateMasjidSettingsRequest;
import com.masjidapp.dto.request.UpdatePaymentSettingsRequest;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.dto.response.MasjidSettingsResponse;
import com.masjidapp.service.SettingsService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/admin/settings")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Admin Settings", description = "Endpoints for managing masjid settings, services, facilities, and payment configuration")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class AdminSettingsController {

    private final SettingsService settingsService;
    private final com.masjidapp.roles.MasjidRoles roles;

    @GetMapping
    @Operation(summary = "Get masjid settings",
            description = "Retrieve current masjid settings including address, contact, services, facilities, and payment info")
    public ResponseEntity<ApiResponse<MasjidSettingsResponse>> getSettings() {
        log.info("GET /admin/settings");
        return ResponseEntity.ok(ApiResponse.success(settingsService.getSettings()));
    }

    @PostMapping
    @Operation(summary = "Update masjid settings",
            description = "Update masjid details including name, about, address, contact, services, facilities, and capacity")
    public ResponseEntity<ApiResponse<MasjidSettingsResponse>> updateSettings(
            @Valid @RequestBody UpdateMasjidSettingsRequest request) {
        log.info("POST /admin/settings - updating masjid settings");
        return ResponseEntity.ok(ApiResponse.success(settingsService.updateSettings(request)));
    }

    @PostMapping("/payment")
    @Operation(summary = "Update payment settings",
            description = "Update bank and payment configuration. Owners only (403 OWNER_ONLY).")
    public ResponseEntity<ApiResponse<MasjidSettingsResponse>> updatePaymentSettings(
            @Valid @RequestBody UpdatePaymentSettingsRequest request) {
        roles.requireOwner();
        log.info("POST /admin/settings/payment - updating payment settings");
        return ResponseEntity.ok(ApiResponse.success(settingsService.updatePaymentSettings(request)));
    }

    @PostMapping(value = "/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "Replace the masjid logo",
            description = "Upload a square PNG or JPEG of at least 1024 × 1024, up to 5 MB")
    public ResponseEntity<ApiResponse<MasjidSettingsResponse>> updateLogo(@RequestParam("file") MultipartFile file) {
        log.info("POST /admin/settings/logo");
        return ResponseEntity.ok(ApiResponse.success(settingsService.updateLogo(file)));
    }

    @GetMapping("/donations")
    @Operation(summary = "Get donation options", description = "Cover-the-fee, anonymous gifts and recent donors")
    public ResponseEntity<ApiResponse<com.masjidapp.dto.settings.DonationOptions>> getDonationOptions() {
        return ResponseEntity.ok(ApiResponse.success(settingsService.getDonationOptions()));
    }

    @PatchMapping("/donations")
    @Operation(summary = "Change donation options", description = "Only the options sent change; each toggle saves on its own")
    public ResponseEntity<ApiResponse<com.masjidapp.dto.settings.DonationOptions>> updateDonationOptions(
            @RequestBody com.masjidapp.dto.settings.DonationOptions options) {
        log.info("PATCH /admin/settings/donations {}", options);
        return ResponseEntity.ok(ApiResponse.success(settingsService.updateDonationOptions(options)));
    }
}

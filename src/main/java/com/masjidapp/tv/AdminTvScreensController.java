package com.masjidapp.tv;

import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.entity.AdminUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Masjid TV settings in the admin (My Masjid → App, website & TV → Manage screens). */
@RestController
@RequestMapping("/admin/tv")
@RequiredArgsConstructor
@Tag(name = "Admin TV", description = "Masjid TV screens, what they show and emergency messages")
@SecurityRequirement(name = "bearerAuth")
public class AdminTvScreensController {

    private final TvDisplayService displayService;
    private final AuthRequestContainer authRequestContainer;

    public record DisplayRequest(@NotNull Boolean showAnnouncements, @NotNull Boolean showEvents,
                                 @NotNull Boolean showCampaign, @NotNull Boolean jumuahMode) {
    }

    public record ThemeRequest(@NotBlank(message = "Pick a colour theme") String theme) {
    }

    /** Either field may be left out to keep it. layout: classic or big. */
    public record ScreenRequest(@Size(max = 40, message = "Keep the name under 40 characters") String name,
                                String layout) {
    }

    /** @param minutes how long to show it (15, 30, 60, 120 or 240); null until stopped */
    public record EmergencyRequest(@NotBlank(message = "Write the message")
                                   @Size(max = 120, message = "Keep it under 120 characters") String message,
                                   Integer minutes, boolean notifyApp) {
    }

    @Operation(summary = "Masjid TV settings and screens")
    @GetMapping
    public ResponseEntity<ApiResponse<TvDisplayService.Overview>> overview() {
        return ResponseEntity.ok(ApiResponse.success(displayService.overview()));
    }

    @Operation(summary = "Choose what the screens show beside the prayer times")
    @PutMapping("/display")
    public ResponseEntity<ApiResponse<TvDisplayService.Overview>> display(@Valid @RequestBody DisplayRequest r) {
        return ResponseEntity.ok(ApiResponse.success(displayService.updateDisplay(
                new TvDisplayService.Display(r.showAnnouncements(), r.showEvents(), r.showCampaign(), r.jumuahMode()))));
    }

    @Operation(summary = "Change the screens' colour theme", description = "emerald, midnight, maroon, teal or daylight")
    @PutMapping("/theme")
    public ResponseEntity<ApiResponse<TvDisplayService.Overview>> theme(@Valid @RequestBody ThemeRequest r) {
        return ResponseEntity.ok(ApiResponse.success(displayService.updateTheme(r.theme())));
    }

    @Operation(summary = "Rename a screen or change its layout", description = "layout: classic or big")
    @PatchMapping("/screens/{id}")
    public ResponseEntity<ApiResponse<TvDisplayService.Overview>> updateScreen(@PathVariable UUID id,
                                                                             @Valid @RequestBody ScreenRequest r) {
        return ResponseEntity.ok(ApiResponse.success(displayService.updateScreen(id, r.name(), r.layout())));
    }

    @Operation(summary = "Disconnect a screen", description = "The TV shows a pairing code again at its next check-in.")
    @DeleteMapping("/screens/{id}")
    public ResponseEntity<ApiResponse<TvDisplayService.Overview>> remove(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(displayService.removeScreen(id)));
    }

    @Operation(summary = "Show an emergency message on every screen")
    @PostMapping("/emergency")
    public ResponseEntity<ApiResponse<TvDisplayService.Overview>> startEmergency(@Valid @RequestBody EmergencyRequest r) {
        AdminUser admin = authRequestContainer.getAdminUser();
        String by = admin.getFullName() != null && !admin.getFullName().isBlank() ? admin.getFullName() : admin.getUsername();
        return ResponseEntity.ok(ApiResponse.success(displayService.startEmergency(r.message(), r.minutes(), r.notifyApp(), by)));
    }

    @Operation(summary = "Stop the emergency message")
    @DeleteMapping("/emergency")
    public ResponseEntity<ApiResponse<TvDisplayService.Overview>> stopEmergency() {
        return ResponseEntity.ok(ApiResponse.success(displayService.stopEmergency()));
    }
}

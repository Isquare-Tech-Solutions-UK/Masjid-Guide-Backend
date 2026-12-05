package com.masjidapp.quicksettings;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** My Masjid → Quick settings: event types and campaign categories. */
@RestController
@RequestMapping("/admin/quick-settings")
@RequiredArgsConstructor
@Tag(name = "Admin Quick Settings", description = "Event types and campaign categories")
@SecurityRequirement(name = "bearerAuth")
public class AdminQuickSettingsController {

    private final QuickSettingsService service;

    @GetMapping
    @Operation(summary = "Event types and campaign categories, with how often each is used")
    public ResponseEntity<ApiResponse<QuickSettings>> get() {
        return ResponseEntity.ok(ApiResponse.success(service.get()));
    }

    @PostMapping("/event-types")
    @Operation(summary = "Add an event type", description = "Up to 10, each up to 20 characters.")
    public ResponseEntity<ApiResponse<QuickSettings>> addEventType(@Valid @RequestBody QuickSettingsRequests.Add body) {
        return ResponseEntity.ok(ApiResponse.success(service.addEventType(body.name())));
    }

    @PatchMapping("/event-types")
    @Operation(summary = "Rename an event type or switch it on or off",
            description = "Renaming renames it on every event. A type with upcoming events can't be switched off (400, details.on).")
    public ResponseEntity<ApiResponse<QuickSettings>> changeEventType(@Valid @RequestBody QuickSettingsRequests.Change body) {
        return ResponseEntity.ok(ApiResponse.success(service.changeEventType(body)));
    }

    @PostMapping("/categories")
    @Operation(summary = "Add a campaign category", description = "Up to 6, each up to 40 characters.")
    public ResponseEntity<ApiResponse<QuickSettings>> addCategory(@Valid @RequestBody QuickSettingsRequests.Add body) {
        return ResponseEntity.ok(ApiResponse.success(service.addCategory(body.name())));
    }

    @PatchMapping("/categories")
    @Operation(summary = "Rename a campaign category or switch it on or off",
            description = "Renaming renames it on every campaign. A category with live campaigns can't be switched off (400, details.on).")
    public ResponseEntity<ApiResponse<QuickSettings>> changeCategory(@Valid @RequestBody QuickSettingsRequests.Change body) {
        return ResponseEntity.ok(ApiResponse.success(service.changeCategory(body)));
    }
}

package com.masjidapp.push;

import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Push registration and announcement opens for the masjid named by X-Masjid-Id. */
@RestController
@RequiredArgsConstructor
@Tag(name = "Member push", description = "App installs register for their masjid's notifications")
@SecurityRequirement(name = "apiKeyAuth")
public class MemberDeviceController {

    public static final String INSTALLATION_HEADER = "X-Installation-Id";

    private final PushService pushService;

    public record RegisterRequest(String fcmToken, String platform, String appVersion) {
    }

    @Operation(summary = "Register an app install",
            description = "Saves the install's push token (call again whenever the token changes). Answers with the "
                    + "masjid's topics, which the app subscribes to. installationId is a random id the app keeps.")
    @PutMapping("/member/devices/{installationId}")
    public ResponseEntity<ApiResponse<PushService.Registered>> register(
            @PathVariable String installationId, @RequestBody RegisterRequest request) {
        return ResponseEntity.ok(ApiResponse.success(pushService.register(
                installationId, request.fcmToken(), request.platform(), request.appVersion())));
    }

    @Operation(summary = "Unregister an app install")
    @DeleteMapping("/member/devices/{installationId}")
    public ResponseEntity<Void> unregister(@PathVariable String installationId) {
        pushService.unregister(installationId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "The masjid's push topics")
    @GetMapping("/member/devices/topics")
    public ResponseEntity<ApiResponse<PushService.Topics>> topics() {
        return ResponseEntity.ok(ApiResponse.success(pushService.topics()));
    }

    @Operation(summary = "Report an announcement opened",
            description = "Send the install's id in X-Installation-Id. Counted once per install.")
    @PostMapping("/member/announcements/{id}/open")
    public ResponseEntity<Void> opened(@PathVariable UUID id,
                                       @RequestHeader(value = INSTALLATION_HEADER, required = false) String installationId) {
        pushService.recordOpen(id, installationId);
        return ResponseEntity.noContent().build();
    }
}

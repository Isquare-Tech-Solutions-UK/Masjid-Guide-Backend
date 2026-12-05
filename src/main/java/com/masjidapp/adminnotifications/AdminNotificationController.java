package com.masjidapp.adminnotifications;

import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The notifications panel in the admin console's top bar. */
@RestController
@RequestMapping("/admin/notifications")
@RequiredArgsConstructor
@Tag(name = "Admin Notifications", description = "Failed donations, milestones, reminders sent and missing prayer times")
@SecurityRequirement(name = "bearerAuth")
public class AdminNotificationController {

    private final AdminNotificationService service;
    private final AuthRequestContainer auth;

    @GetMapping
    @Operation(summary = "The last 30 days, newest first, with how many are unread")
    public ResponseEntity<ApiResponse<AdminNotificationsView>> list() {
        return ResponseEntity.ok(ApiResponse.success(service.list(auth.getAdminUser())));
    }

    @PostMapping("/read-all")
    @Operation(summary = "Mark all as read", description = "For you only; other admins keep their own unread dots.")
    public ResponseEntity<ApiResponse<AdminNotificationsView>> readAll() {
        return ResponseEntity.ok(ApiResponse.success(service.markAllRead(auth.getAdminUser())));
    }
}

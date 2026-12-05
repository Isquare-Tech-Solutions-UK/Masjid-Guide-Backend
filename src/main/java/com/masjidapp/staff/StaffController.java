package com.masjidapp.staff;

import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.dto.request.LoginRequest;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.dto.response.MessageResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Staff console API for iSquare staff. Every route except login needs a staff
 * token (ROLE_PLATFORM_STAFF, see SecurityConfig).
 */
@RestController
@RequestMapping("/staff")
@RequiredArgsConstructor
@Tag(name = "Staff", description = "Platform staff: onboard and manage masjids")
public class StaffController {

    private final StaffService staffService;
    private final AuthRequestContainer authRequestContainer;

    public record StatusRequest(@NotBlank String status) {
    }

    public record InviteRequest(@NotBlank @Email String email) {
    }

    @Operation(summary = "Staff login", description = "Returns a 30-minute staff token. There is no refresh token: sign in again.")
    @PostMapping("/auth/login")
    public ResponseEntity<ApiResponse<StaffService.StaffToken>> login(@Valid @RequestBody LoginRequest request) {
        return ResponseEntity.ok(ApiResponse.success(staffService.login(request.getEmail(), request.getPassword())));
    }

    @Operation(summary = "List masjids")
    @GetMapping("/masjids")
    public ResponseEntity<ApiResponse<List<MasjidSummary>>> listMasjids() {
        return ResponseEntity.ok(ApiResponse.success(staffService.listMasjids()));
    }

    @Operation(summary = "Onboard a masjid",
            description = "Creates the masjid, its settings and donation causes, and its first admin, who is emailed a link to choose a password.")
    @PostMapping("/masjids")
    public ResponseEntity<ApiResponse<OnboardingResult>> createMasjid(@Valid @RequestBody CreateMasjidRequest request,
                                                                      HttpServletRequest http) {
        OnboardingResult result = staffService.createMasjid(request, authRequestContainer.getAdminUser(),
                http.getRemoteAddr(), http.getHeader("User-Agent"));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(result));
    }

    @Operation(summary = "Suspend or reactivate a masjid",
            description = "A suspended masjid's apps, website, TV and admin pages answer 403 MASJID_SUSPENDED.")
    @PostMapping("/masjids/{id}/status")
    public ResponseEntity<ApiResponse<MasjidSummary>> setStatus(@PathVariable UUID id,
                                                                @Valid @RequestBody StatusRequest request,
                                                                HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success(staffService.setStatus(id, request.status(),
                authRequestContainer.getAdminUser(), http.getRemoteAddr(), http.getHeader("User-Agent"))));
    }

    @Operation(summary = "Resend an admin's invitation")
    @PostMapping("/masjids/{id}/invite")
    public ResponseEntity<ApiResponse<MessageResponse>> resendInvite(@PathVariable UUID id,
                                                                     @Valid @RequestBody InviteRequest request) {
        staffService.resendInvite(id, request.email());
        return ResponseEntity.ok(ApiResponse.success(MessageResponse.of("Invitation sent")));
    }
}

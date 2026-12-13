package com.masjidapp.account;

import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.dto.response.AdminUserResponse;
import com.masjidapp.dto.response.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** My account: your details, your password and the admins who can sign in to this masjid, with their roles. */
@RestController
@RequestMapping("/admin/account")
@RequiredArgsConstructor
@Tag(name = "Admin Account", description = "My account and admin logins")
@SecurityRequirement(name = "bearerAuth")
public class AccountController {

    private final AccountService service;
    private final AuthRequestContainer auth;

    @GetMapping
    @Operation(summary = "Your details and this masjid's admins")
    public ResponseEntity<ApiResponse<AccountView>> get() {
        return ResponseEntity.ok(ApiResponse.success(service.view(auth.getAdminUser())));
    }

    @PutMapping("/details")
    @Operation(summary = "Save your name, mobile and email",
            description = "A new email is kept as pendingEmail until the link sent to it is opened (24 hours).")
    public ResponseEntity<ApiResponse<AccountView>> details(@Valid @RequestBody AccountRequests.Details body) {
        return ResponseEntity.ok(ApiResponse.success(service.updateDetails(auth.getAdminUser(), body)));
    }

    @PostMapping("/email/resend")
    @Operation(summary = "Send the new-email link again",
            description = "For the email change waiting to be confirmed: a fresh 24-hour link; the old one stops working.")
    public ResponseEntity<ApiResponse<AccountView>> resendEmail() {
        return ResponseEntity.ok(ApiResponse.success(service.resendEmailConfirmation(auth.getAdminUser())));
    }

    @DeleteMapping("/email/pending")
    @Operation(summary = "Cancel the email change", description = "The link sent to the new address stops working; you keep your current email.")
    public ResponseEntity<ApiResponse<AccountView>> cancelEmailChange() {
        return ResponseEntity.ok(ApiResponse.success(service.cancelEmailChange(auth.getAdminUser())));
    }

    @GetMapping("/masjids")
    @Operation(summary = "The masjids you can manage",
            description = "current marks this session's masjid. Switch with POST /admin/auth/switch-masjid.")
    public ResponseEntity<ApiResponse<java.util.List<AccountView.MyMasjid>>> masjids() {
        return ResponseEntity.ok(ApiResponse.success(service.myMasjids(auth.getAdminUser())));
    }

    @PutMapping("/password")
    @Operation(summary = "Change your password", description = "8+ characters with a number. Signs out every other device.")
    public ResponseEntity<ApiResponse<Void>> password(@Valid @RequestBody AccountRequests.Password body,
                                                      @CookieValue(name = "refreshToken", required = false) String refreshToken) {
        service.changePassword(auth.getAdminUser(), body, refreshToken);
        return ResponseEntity.ok(ApiResponse.success(null));
    }

    @PutMapping("/onboarding")
    @Operation(summary = "Save your place in the first-sign-in set-up",
            description = "Only for admins our team created (onboarding not null). Finishing or skipping ends it for good.")
    public ResponseEntity<ApiResponse<AdminUserResponse.OnboardingView>> onboarding(
            @Valid @RequestBody AccountRequests.Onboarding body) {
        return ResponseEntity.ok(ApiResponse.success(service.saveOnboarding(auth.getAdminUser(), body)));
    }

    @PostMapping("/admins")
    @Operation(summary = "Invite an admin", description = "Owners only. Someone new gets an email with a link to choose a password (7 days); someone "
            + "who already has a Masjid Guide login is added and keeps it (invited.existingLogin). role is owner or admin (default admin).")
    public ResponseEntity<ApiResponse<AccountView>> invite(@Valid @RequestBody AccountRequests.Invite body) {
        return ResponseEntity.ok(ApiResponse.success(service.invite(auth.getAdminUser(), body)));
    }

    @PostMapping("/admins/{id}/resend")
    @Operation(summary = "Send an invite again, with a fresh 7-day link", description = "Owners only.")
    public ResponseEntity<ApiResponse<AccountView>> resend(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(service.resend(auth.getAdminUser(), id)));
    }

    @DeleteMapping("/admins/{id}")
    @Operation(summary = "Remove an admin or cancel an invite",
            description = "Owners only. Signs them out of this masjid at once. Not yourself, never the last admin and never the last owner.")
    public ResponseEntity<ApiResponse<AccountView>> remove(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(service.remove(auth.getAdminUser(), id)));
    }

    @PutMapping("/admins/{id}/role")
    @Operation(summary = "Make an admin an owner, or an owner an admin",
            description = "Owners only. The masjid always keeps at least one owner. 403 OWNER_ONLY for admins.")
    public ResponseEntity<ApiResponse<AccountView>> role(@PathVariable UUID id, @Valid @RequestBody AccountRequests.Role body) {
        return ResponseEntity.ok(ApiResponse.success(service.changeRole(auth.getAdminUser(), id, body.role())));
    }

    @PostMapping("/admins/{id}/restore")
    @Operation(summary = "Undo a cancelled invite", description = "Owners only. Within a minute of cancelling; the same link works again.")
    public ResponseEntity<ApiResponse<AccountView>> restore(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(service.restoreInvite(auth.getAdminUser(), id)));
    }
}

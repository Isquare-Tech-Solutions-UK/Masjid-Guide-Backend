package com.masjidapp.controller.admin;

import com.masjidapp.account.AccountRequests;
import com.masjidapp.account.AccountService;
import com.masjidapp.dto.request.ChangePasswordRequest;
import com.masjidapp.dto.request.ForgotPasswordRequest;
import com.masjidapp.dto.request.ResetLinkCheckRequest;
import com.masjidapp.dto.request.ResetPasswordRequest;
import com.masjidapp.dto.request.LoginRequest;
import com.masjidapp.dto.response.AdminUserResponse;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.dto.response.LoginResponse;
import com.masjidapp.dto.response.MessageResponse;
import com.masjidapp.dto.response.RefreshTokenResponse;
import com.masjidapp.dto.response.ResetLinkResponse;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.service.AuthService;
import com.masjidapp.service.PasswordResetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Arrays;

@RestController
@RequestMapping("/admin/auth")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Admin Authentication", description = "Endpoints for admin user authentication")
public class AdminAuthController {

    private static final String REFRESH_TOKEN_COOKIE_NAME = "refreshToken";
    private static final int REFRESH_TOKEN_COOKIE_MAX_AGE = 7 * 24 * 60 * 60; // 7 days in seconds

    private final AuthService authService;
    private final AdminUserRepository adminUserRepository;
    private final PasswordResetService passwordResetService;
    private final AccountService accountService;

    /** Body of POST /admin/auth/switch-masjid. */
    public record SwitchMasjidRequest(@jakarta.validation.constraints.NotNull(message = "Choose a masjid") java.util.UUID masjidId) {
    }

    /** Answer of POST /admin/auth/invite/renew. */
    public record InviteRenewed(String email) {
    }

    /**
     * POST /admin/auth/forgot-password
     * Always answers the same, whether or not the email is an admin.
     */
    @Operation(summary = "Forgot Password", description = "Emails a 30-minute reset link if the email belongs to an admin. "
            + "The answer is the same either way. A few requests per email and per network address in 15 minutes send an email; more are ignored.")
    @PostMapping("/forgot-password")
    public ResponseEntity<ApiResponse<MessageResponse>> forgotPassword(@Valid @RequestBody ForgotPasswordRequest request,
                                                                       HttpServletRequest http) {
        passwordResetService.requestReset(request.getEmail(), http.getRemoteAddr());
        return ResponseEntity.ok(ApiResponse.success(
                MessageResponse.of("If that email belongs to an admin, a reset link is on its way.")));
    }

    /**
     * POST /admin/auth/reset-password/check
     * Who a reset or invitation link is for, and whether it has expired.
     */
    @Operation(summary = "Check a reset link", description = "Answers the link's email, purpose and status: ready, expired, used "
            + "or replaced (a newer link was sent). An unknown token, or a cancelled invite, fails with LINK_INVALID.")
    @PostMapping("/reset-password/check")
    public ResponseEntity<ApiResponse<ResetLinkResponse>> checkResetLink(@Valid @RequestBody ResetLinkCheckRequest request) {
        return ResponseEntity.ok(ApiResponse.success(passwordResetService.checkLink(request.getToken())));
    }

    /**
     * POST /admin/auth/reset-password
     * Sets a password from a reset or invitation link, and signs out every session.
     */
    @Operation(summary = "Reset Password", description = "Sets a new password (8+ characters with a number) from a reset or invitation link. "
            + "All existing sessions are signed out. TOKEN_EXPIRED, LINK_USED or LINK_INVALID when the link can't be used.")
    @PostMapping("/reset-password")
    public ResponseEntity<ApiResponse<MessageResponse>> resetPassword(@Valid @RequestBody ResetPasswordRequest request) {
        passwordResetService.resetPassword(request.getToken(), request.getNewPassword());
        return ResponseEntity.ok(ApiResponse.success(MessageResponse.of("Password updated. You can sign in now.")));
    }

    /**
     * POST /admin/auth/invite/renew
     * From an expired invitation link: a fresh 7-day invite to the same address.
     */
    @Operation(summary = "Renew an expired invite", description = "From an expired invitation link: emails a fresh 7-day invite, "
            + "if the person still hasn't chosen a password and is still an admin of the masjid. LINK_INVALID otherwise.")
    @PostMapping("/invite/renew")
    public ResponseEntity<ApiResponse<InviteRenewed>> renewInvite(@Valid @RequestBody ResetLinkCheckRequest request) {
        return ResponseEntity.ok(ApiResponse.success(new InviteRenewed(passwordResetService.renewInvite(request.getToken()))));
    }

    /**
     * POST /admin/auth/switch-masjid
     * Moves this session to another masjid the admin manages.
     */
    @Operation(summary = "Switch masjid", description = "For an admin of several masjids: new tokens for the chosen one (like a sign-in), "
            + "and this session's old refresh token stops working. NOT_FOUND if you aren't an admin there.")
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
    @PostMapping("/switch-masjid")
    public ResponseEntity<ApiResponse<LoginResponse>> switchMasjid(@AuthenticationPrincipal UserDetails userDetails,
                                                                   @Valid @RequestBody SwitchMasjidRequest request,
                                                                   HttpServletRequest http,
                                                                   HttpServletResponse response) {
        AdminUser adminUser = adminUserRepository.findByEmail(userDetails.getUsername()).orElseThrow();
        LoginResponse switched = authService.switchMasjid(adminUser.getId(), request.masjidId(), extractRefreshTokenFromCookie(http));
        setRefreshTokenCookie(response, switched.getRefreshToken());
        return ResponseEntity.ok(ApiResponse.success(switched));
    }

    @Operation(summary = "Admin Login", description = "Authenticate an admin user with email and password. Returns a JWT access token in the response body and sets a refresh token as an HttpOnly cookie.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Login successful"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Invalid credentials", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
    })
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<LoginResponse>> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletResponse response) {
        log.info("Login request received for email: {}", request.getEmail());

        LoginResponse loginResponse = authService.login(request);

        // Set refresh token as HttpOnly cookie
        setRefreshTokenCookie(response, loginResponse.getRefreshToken());

        return ResponseEntity.ok(ApiResponse.success(loginResponse));
    }

    /**
     * POST /admin/auth/refresh
     * Get new access token using refresh token cookie
     */
    @Operation(summary = "Refresh Token", description = "Get a new access token using the refresh token stored in HttpOnly cookie.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Token refreshed successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized - invalid refresh token", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
    })
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<RefreshTokenResponse>> refreshToken(HttpServletRequest request) {
        String refreshToken = extractRefreshTokenFromCookie(request);

        if (refreshToken == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(null);
        }

        RefreshTokenResponse refreshResponse = authService.refreshToken(refreshToken);

        return ResponseEntity.ok(ApiResponse.success(refreshResponse));
    }

    /**
     * POST /admin/auth/logout
     * Invalidate refresh token and clear cookies
     */
    @Operation(summary = "Admin Logout", description = "Invalidate the current refresh token and clear the refresh token cookie.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Logged out successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
    })
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<MessageResponse>> logout(
            @AuthenticationPrincipal UserDetails userDetails,
            HttpServletResponse response) {

        if (userDetails != null) {
            String email = userDetails.getUsername();
            log.info("Processing logout for user: {}", email);
            adminUserRepository.findByEmail(email)
                    .ifPresent(u -> authService.logout(u.getId()));
        } else {
            log.info("Processing anonymous logout (clearing cookies)");
        }

        // Always clear refresh token cookie
        clearRefreshTokenCookie(response);

        return ResponseEntity.ok(ApiResponse.success(MessageResponse.of("Logged out successfully")));
    }

    /**
     * GET /admin/auth/me
     * Get details of currently authenticated admin user
     */
    @Operation(summary = "Get Current User", description = "Get details of the currently authenticated admin user.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Current user details retrieved successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
    })
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<AdminUserResponse>> getCurrentUser(
            @AuthenticationPrincipal UserDetails userDetails) {
        AdminUser adminUser = adminUserRepository.findByEmail(userDetails.getUsername())
                .orElseThrow();

        AdminUserResponse userResponse = authService.getCurrentUser(adminUser.getId());

        return ResponseEntity.ok(ApiResponse.success(userResponse));
    }

    /**
     * PUT /admin/auth/change-password
     * Change current user's password
     */
    @Operation(summary = "Change Password", description = "Older path for PUT /admin/account/password, with the same rules (8+ characters with a number) "
            + "and the same security email. Signs out every session, this one included.")
    @ApiResponses(value = {
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Password changed successfully"),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error or invalid password", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
            @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
    })
    @io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
    @PutMapping("/change-password")
    public ResponseEntity<ApiResponse<MessageResponse>> changePassword(
            @AuthenticationPrincipal UserDetails userDetails,
            @Valid @RequestBody ChangePasswordRequest request,
            HttpServletResponse response) {
        AdminUser adminUser = adminUserRepository.findByEmail(userDetails.getUsername())
                .orElseThrow();

        accountService.changePassword(adminUser,
                new AccountRequests.Password(request.getCurrentPassword(), request.getNewPassword()), null);

        // Clear refresh token cookie (user needs to login again)
        clearRefreshTokenCookie(response);

        return ResponseEntity.ok(ApiResponse.success(MessageResponse.of("Password changed successfully")));
    }

    /**
     * Set refresh token as HttpOnly secure cookie
     */
    private void setRefreshTokenCookie(HttpServletResponse response, String refreshToken) {
        Cookie cookie = new Cookie(REFRESH_TOKEN_COOKIE_NAME, refreshToken);
        cookie.setHttpOnly(true);
        cookie.setSecure(true); // Must be true for SameSite=None
        cookie.setPath("/"); // Must be "/" so frontend middleware can read it
        cookie.setMaxAge(REFRESH_TOKEN_COOKIE_MAX_AGE);
        cookie.setAttribute("SameSite", "None"); // Required for cross-site (Vercel -> EC2)
        response.addCookie(cookie);
    }

    /**
     * Clear refresh token cookie
     */
    private void clearRefreshTokenCookie(HttpServletResponse response) {
        Cookie cookie = new Cookie(REFRESH_TOKEN_COOKIE_NAME, "");
        cookie.setHttpOnly(true);
        cookie.setSecure(true); // Must be true for SameSite=None
        cookie.setPath("/"); // Must match the creation path
        cookie.setMaxAge(0);
        cookie.setAttribute("SameSite", "None");
        response.addCookie(cookie);
    }

    /**
     * Extract refresh token from cookie
     */
    private String extractRefreshTokenFromCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }

        return Arrays.stream(cookies)
                .filter(cookie -> REFRESH_TOKEN_COOKIE_NAME.equals(cookie.getName()))
                .map(Cookie::getValue)
                .findFirst()
                .orElse(null);
    }

}

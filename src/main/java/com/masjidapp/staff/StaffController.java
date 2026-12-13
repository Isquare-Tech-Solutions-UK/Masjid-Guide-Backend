package com.masjidapp.staff;

import com.masjidapp.account.AccountRequests;
import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.dto.response.MessageResponse;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.plans.PlanService;
import com.masjidapp.staff.ConsoleRequests.Details;
import com.masjidapp.staff.ConsoleRequests.EmailLogin;
import com.masjidapp.staff.ConsoleRequests.NotAFit;
import com.masjidapp.staff.ConsoleRequests.Onboard;
import com.masjidapp.staff.ConsoleRequests.Plan;
import com.masjidapp.staff.ConsoleRequests.PlanFeatures;
import com.masjidapp.staff.ConsoleRequests.Remove;
import com.masjidapp.staff.ConsoleRequests.StaffLogin;
import com.masjidapp.staff.ConsoleRequests.Status;
import com.masjidapp.staff.ConsoleViews.ActivityEntry;
import com.masjidapp.staff.ConsoleViews.AddressCheck;
import com.masjidapp.staff.ConsoleViews.CallRequest;
import com.masjidapp.staff.ConsoleViews.LoginDetails;
import com.masjidapp.staff.ConsoleViews.MasjidDetail;
import com.masjidapp.staff.ConsoleViews.MasjidRow;
import com.masjidapp.staff.ConsoleViews.StaffMe;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;

/**
 * The MG Console API, for our team (platform staff). Every route except login
 * needs a staff token (ROLE_PLATFORM_STAFF, see SecurityConfig).
 */
@RestController
@RequestMapping("/staff")
@RequiredArgsConstructor
@Tag(name = "Staff", description = "MG Console: our team onboards and manages masjids")
public class StaffController {

    private final StaffService staffService;
    private final ConsoleService consoleService;
    private final ConsoleCalls consoleCalls;
    private final ConsoleActivity consoleActivity;
    private final ConsoleAdmins consoleAdmins;
    private final PlanService planService;
    private final AuthRequestContainer authRequestContainer;

    public record InviteRequest(@NotBlank @Email String email) {
    }

    // ---- Auth ----

    @Operation(summary = "Staff sign-in",
            description = "Username or email. Returns a staff token (12 hours, or 7 days with remember). There is no refresh token.")
    @PostMapping("/auth/login")
    public ResponseEntity<ApiResponse<StaffService.StaffToken>> login(@Valid @RequestBody StaffLogin request) {
        return ResponseEntity.ok(ApiResponse.success(
                staffService.login(request.login(), request.password(), request.remember())));
    }

    @Operation(summary = "The signed-in team member")
    @GetMapping("/me")
    public ResponseEntity<ApiResponse<StaffMe>> me() {
        AdminUser me = authRequestContainer.getAdminUser();
        return ResponseEntity.ok(ApiResponse.success(new StaffMe(me.getId(), me.getFullName(), me.getEmail(),
                me.getUsername(), me.getStaffTeam() != null ? me.getStaffTeam() : "Our team")));
    }

    // ---- Masjids ----

    @Operation(summary = "List masjids", description = "Newest first; removed masjids are left out.")
    @GetMapping("/masjids")
    public ResponseEntity<ApiResponse<List<MasjidRow>>> listMasjids() {
        return ResponseEntity.ok(ApiResponse.success(consoleService.list()));
    }

    @Operation(summary = "Is this web address free?")
    @GetMapping("/masjids/address-check")
    public ResponseEntity<ApiResponse<AddressCheck>> checkAddress(@RequestParam String slug) {
        return ResponseEntity.ok(ApiResponse.success(consoleService.checkAddress(slug)));
    }

    @Operation(summary = "One masjid: details, set-up progress, plan, admin login and recent activity")
    @GetMapping("/masjids/{id}")
    public ResponseEntity<ApiResponse<MasjidDetail>> getMasjid(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(consoleService.detail(id)));
    }

    @Operation(summary = "Onboard a masjid",
            description = "From the console: details, web address, the admin's username and temporary password, plan and products. "
                    + "The older form (name, adminEmail, adminFullName) still invites the admin by email.")
    @PostMapping("/masjids")
    public ResponseEntity<ApiResponse<Object>> createMasjid(@Valid @RequestBody Onboard request,
                                                            HttpServletRequest http) {
        Object result = request.legacy()
                ? staffService.createMasjid(request.toLegacy(), actor(http).staff(), http.getRemoteAddr(),
                http.getHeader("User-Agent"))
                : consoleService.onboard(request, actor(http));
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(result));
    }

    @Operation(summary = "Edit a masjid's details")
    @PutMapping("/masjids/{id}")
    public ResponseEntity<ApiResponse<MasjidDetail>> updateMasjid(@PathVariable UUID id,
                                                                  @Valid @RequestBody Details request,
                                                                  HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success(consoleService.update(id, request, actor(http))));
    }

    @Operation(summary = "Change a masjid's logo")
    @PostMapping(value = "/masjids/{id}/logo", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApiResponse<MessageResponse>> uploadLogo(@PathVariable UUID id,
                                                                   @RequestPart("file") MultipartFile file,
                                                                   HttpServletRequest http) {
        consoleService.uploadLogo(id, file, actor(http));
        return ResponseEntity.ok(ApiResponse.success(MessageResponse.of("Logo updated")));
    }

    @Operation(summary = "Reset the admin's password",
            description = "Makes a new temporary password (7 days); the old password and sessions stop working.")
    @PostMapping("/masjids/{id}/reset-password")
    public ResponseEntity<ApiResponse<LoginDetails>> resetPassword(@PathVariable UUID id, HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success(consoleService.resetPassword(id, actor(http))));
    }

    @Operation(summary = "Email the admin their login", description = "With their current temporary password.")
    @PostMapping("/masjids/{id}/email-login")
    public ResponseEntity<ApiResponse<MessageResponse>> emailLogin(@PathVariable UUID id,
                                                                   @Valid @RequestBody EmailLogin request,
                                                                   HttpServletRequest http) {
        consoleService.emailLogin(id, request.temporaryPassword(), actor(http));
        return ResponseEntity.ok(ApiResponse.success(MessageResponse.of("Login details emailed")));
    }

    @Operation(summary = "Pause or turn back on",
            description = "A paused (suspended) masjid's apps, website, TV and admin pages answer 403 MASJID_SUSPENDED.")
    @PostMapping("/masjids/{id}/status")
    public ResponseEntity<ApiResponse<MasjidDetail>> setStatus(@PathVariable UUID id,
                                                               @Valid @RequestBody Status request,
                                                               HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success(
                consoleService.setStatus(id, request.status(), request.reason(), actor(http))));
    }

    @Operation(summary = "Remove a masjid", description = "Type its name to confirm. It stops at once; data is kept for 30 days.")
    @PostMapping("/masjids/{id}/remove")
    public ResponseEntity<ApiResponse<MessageResponse>> remove(@PathVariable UUID id,
                                                               @Valid @RequestBody Remove request,
                                                               HttpServletRequest http) {
        consoleService.remove(id, request.confirmName(), actor(http));
        return ResponseEntity.ok(ApiResponse.success(MessageResponse.of("Masjid removed")));
    }

    @Operation(summary = "Change the masjid's plan", description = "The masjid gets the new plan's features at once.")
    @PutMapping("/masjids/{id}/plan")
    public ResponseEntity<ApiResponse<MasjidDetail>> changePlan(@PathVariable UUID id,
                                                                @Valid @RequestBody Plan request,
                                                                HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success(consoleService.changePlan(id, request.plan(), actor(http))));
    }

    // ---- Plans ----

    /** The features every plan can include, and the plans with how many masjids are on each. */
    public record PlansOverview(List<PlanService.FeatureInfo> features, List<PlanService.PlanWithCount> plans) {
    }

    @Operation(summary = "Plans and what each includes")
    @GetMapping("/plans")
    public ResponseEntity<ApiResponse<PlansOverview>> plans() {
        return ResponseEntity.ok(ApiResponse.success(
                new PlansOverview(PlanService.featureInfo(), planService.withCounts())));
    }

    @Operation(summary = "Change what a plan includes",
            description = "On/off features take true or false; limits a whole number, or null for unlimited. "
                    + "Keys left out keep their value. Applies at once to every masjid on the plan.")
    @PutMapping("/plans/{key}")
    public ResponseEntity<ApiResponse<PlanService.PlanWithCount>> updatePlan(@PathVariable String key,
                                                                            @Valid @RequestBody PlanFeatures request,
                                                                            HttpServletRequest http) {
        return ResponseEntity.ok(ApiResponse.success(planService.update(key, request.features(),
                authRequestContainer.getAdminUser(), http.getRemoteAddr(), http.getHeader("User-Agent"))));
    }

    @Operation(summary = "Resend an admin's invitation (older email-invite admins)")
    @PostMapping("/masjids/{id}/invite")
    public ResponseEntity<ApiResponse<MessageResponse>> resendInvite(@PathVariable UUID id,
                                                                     @Valid @RequestBody InviteRequest request) {
        staffService.resendInvite(id, request.email());
        return ResponseEntity.ok(ApiResponse.success(MessageResponse.of("Invitation sent")));
    }

    // ---- A masjid's admins (MG-229) ----

    @Operation(summary = "A masjid's admins", description = "Everyone who can sign in to the masjid, with status active, invited or expired.")
    @GetMapping("/masjids/{id}/admins")
    public ResponseEntity<ApiResponse<ConsoleAdmins.AdminsView>> admins(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(consoleAdmins.list(id)));
    }

    @Operation(summary = "Invite an admin", description = "Someone new gets a 7-day link to choose a password; someone who already has "
            + "a Masjid Guide login is added and keeps it (invited.existingLogin). role is owner or admin (default admin).")
    @PostMapping("/masjids/{id}/admins")
    public ResponseEntity<ApiResponse<ConsoleAdmins.AdminsView>> inviteAdmin(@PathVariable UUID id,
                                                                             @Valid @RequestBody AccountRequests.Invite request) {
        return ResponseEntity.ok(ApiResponse.success(consoleAdmins.invite(id, request, authRequestContainer.getAdminUser())));
    }

    @Operation(summary = "Send an invite again", description = "A fresh 7-day link; the old one stops working. Not for someone who already has a login.")
    @PostMapping("/masjids/{id}/admins/{adminId}/resend")
    public ResponseEntity<ApiResponse<ConsoleAdmins.AdminsView>> resendAdminInvite(@PathVariable UUID id, @PathVariable UUID adminId) {
        return ResponseEntity.ok(ApiResponse.success(consoleAdmins.resend(id, adminId)));
    }

    @Operation(summary = "Remove an admin or cancel an invite",
            description = "They're signed out of the masjid at once. Never the last admin or the last owner.")
    @DeleteMapping("/masjids/{id}/admins/{adminId}")
    public ResponseEntity<ApiResponse<ConsoleAdmins.AdminsView>> removeAdmin(@PathVariable UUID id, @PathVariable UUID adminId) {
        return ResponseEntity.ok(ApiResponse.success(consoleAdmins.remove(id, adminId, authRequestContainer.getAdminUser())));
    }

    // ---- Call requests ----

    @Operation(summary = "Calls booked on masjidguide.com")
    @GetMapping("/call-requests")
    public ResponseEntity<ApiResponse<List<CallRequest>>> callRequests() {
        return ResponseEntity.ok(ApiResponse.success(consoleCalls.list()));
    }

    @Operation(summary = "One call request")
    @GetMapping("/call-requests/{id}")
    public ResponseEntity<ApiResponse<CallRequest>> callRequest(@PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(consoleCalls.get(id)));
    }

    @Operation(summary = "Mark a call request as not a fit")
    @PostMapping("/call-requests/{id}/not-a-fit")
    public ResponseEntity<ApiResponse<CallRequest>> notAFit(@PathVariable UUID id,
                                                            @Valid @RequestBody(required = false) NotAFit request) {
        return ResponseEntity.ok(ApiResponse.success(consoleCalls.notAFit(id, request == null ? null : request.reason(),
                authRequestContainer.getAdminUser().getFullName())));
    }

    // ---- Activity ----

    @Operation(summary = "Activity log", description = "Newest first; one masjid's with masjidId.")
    @GetMapping("/activity")
    public ResponseEntity<ApiResponse<List<ActivityEntry>>> activity(@RequestParam(required = false) UUID masjidId) {
        return ResponseEntity.ok(ApiResponse.success(consoleActivity.entries(masjidId)));
    }

    @Operation(summary = "Activity log as CSV")
    @GetMapping(value = "/activity.csv", produces = "text/csv")
    public ResponseEntity<byte[]> activityCsv(@RequestParam(required = false) UUID masjidId,
                                              @RequestParam(required = false) String type,
                                              @RequestParam(required = false) Integer days) {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"mg-console-activity.csv\"")
                .contentType(new MediaType("text", "csv", StandardCharsets.UTF_8))
                .body(consoleActivity.csv(masjidId, type, days).getBytes(StandardCharsets.UTF_8));
    }

    private ConsoleService.Actor actor(HttpServletRequest http) {
        return new ConsoleService.Actor(authRequestContainer.getAdminUser(), http.getRemoteAddr(),
                http.getHeader("User-Agent"));
    }
}

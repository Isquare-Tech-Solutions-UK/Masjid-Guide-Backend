package com.masjidapp.account;

import com.masjidapp.dto.response.AdminUserResponse;
import com.masjidapp.email.BrandedEmail;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.AuditLog;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.PasswordResetToken;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.exception.TokenExpiredException;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.AuditLogRepository;
import com.masjidapp.repository.PasswordResetTokenRepository;
import com.masjidapp.repository.RefreshTokenRepository;
import com.masjidapp.service.PasswordResetService;
import com.masjidapp.entity.MasjidRole;
import com.masjidapp.roles.MasjidRoles;
import com.masjidapp.tenant.CurrentMasjid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * My account (Figma 11.03–11.11). Each admin is an owner or an admin of the
 * masjid (MG-223): only owners invite, remove and change the role of admins,
 * and a masjid always keeps at least one owner. An email change waits for the new address to be confirmed (24 h); a new
 * password signs out every other session; an invite link works for 7 days;
 * removing an admin signs them out of this masjid at once, and the last admin
 * can't be removed.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AccountService {

    static final Duration EMAIL_CONFIRM_VALIDITY = Duration.ofHours(24);
    /** How long "Undo" can bring back a cancelled invite. */
    static final Duration UNDO_WINDOW = Duration.ofSeconds(60);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final CurrentMasjid currentMasjid;
    private final AdminUserRepository adminUserRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordResetService passwordResetService;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final MasjidRoles roles;

    @Value("${app.links.console-url:https://admin.masjidguide.com}")
    private String consoleUrl;

    @Transactional(readOnly = true)
    public AccountView view(AdminUser me) {
        UUID masjidId = currentMasjid.id();
        LocalDateTime now = LocalDateTime.now();
        List<AccountView.Admin> admins = new ArrayList<>();
        for (AdminMasjidMembership m : membershipRepository.findByMasjidIdOrderByCreatedAtAsc(masjidId)) {
            adminUserRepository.findById(m.getAdminUserId()).ifPresent(a -> admins.add(adminOf(a, m, me, now)));
        }
        AdminUser fresh = adminUserRepository.findById(me.getId()).orElse(me);
        return new AccountView(new AccountView.Me(fresh.getId(), fresh.getFullName(), fresh.getMobile(), fresh.getEmail(),
                pendingEmail(fresh, now), roles.roleOf(fresh.getId())), admins);
    }

    @Transactional
    public AccountView updateDetails(AdminUser me, AccountRequests.Details d) {
        AdminUser admin = adminUserRepository.findById(me.getId()).orElseThrow();
        admin.setFullName(d.fullName().trim());
        admin.setMobile(com.masjidapp.validation.UkFormats.normalizePhone(d.mobile()));
        String email = d.email().trim().toLowerCase(Locale.ROOT);
        if (!email.equals(admin.getEmail())) {
            if (adminUserRepository.findByEmail(email).filter(other -> !other.getId().equals(admin.getId())).isPresent()) {
                throw MARequestException.forField("email", "That email is used by another account");
            }
            String token = newToken();
            admin.setPendingEmail(email);
            admin.setPendingEmailTokenHash(hash(token));
            admin.setPendingEmailExpiresAt(LocalDateTime.now().plus(EMAIL_CONFIRM_VALIDITY));
            String link = consoleUrl.replaceAll("/+$", "") + "/confirm-email?token=" + token;
            String html = BrandedEmail.confirmNewEmail(admin.getFullName(), link, admin.getEmail(),
                    (int) EMAIL_CONFIRM_VALIDITY.toHours());
            emailService.send(email, "Confirm your new email for Masjid Guide", """
                    Assalamu alaikum %s,

                    Please confirm this is your new email for signing in to Masjid Guide (the link works for 24 hours):

                    %s

                    Until you do, keep signing in with %s.

                    Masjid Guide
                    """.formatted(admin.getFullName(), link, admin.getEmail()), html);
            log.info("Email change requested for admin {}", admin.getId());
        }
        adminUserRepository.save(admin);
        return view(admin);
    }

    /** From the link in the confirmation email: the new address replaces the old one. */
    @Transactional
    public void confirmEmail(String token) {
        LocalDateTime now = LocalDateTime.now();
        AdminUser admin = adminUserRepository.findByPendingEmailTokenHash(hash(token))
                .filter(a -> a.getPendingEmailExpiresAt() != null && now.isBefore(a.getPendingEmailExpiresAt()))
                .orElseThrow(() -> new TokenExpiredException("This link is invalid or has expired"));
        if (adminUserRepository.findByEmail(admin.getPendingEmail()).filter(o -> !o.getId().equals(admin.getId())).isPresent()) {
            throw new TokenExpiredException("That email is now used by another account");
        }
        String old = admin.getEmail();
        admin.setEmail(admin.getPendingEmail());
        admin.setPendingEmail(null);
        admin.setPendingEmailTokenHash(null);
        admin.setPendingEmailExpiresAt(null);
        adminUserRepository.save(admin);
        emailService.send(old, "Your Masjid Guide email has changed", """
                Assalamu alaikum %s,

                You now sign in to Masjid Guide with %s. If this wasn't you, contact us straight away.

                Masjid Guide
                """.formatted(admin.getFullName(), admin.getEmail()),
                BrandedEmail.emailChanged(admin.getFullName(), admin.getEmail()));
        log.info("Email changed for admin {}", admin.getId());
    }

    /**
     * Saves where the admin is in the first-sign-in onboarding (MG Dashboard 13),
     * so the next sign-in reopens the first unfinished step. Once it is done or
     * skipped it stays that way; an admin it was never offered to is refused.
     */
    @Transactional
    public AdminUserResponse.OnboardingView saveOnboarding(AdminUser me, AccountRequests.Onboarding body) {
        AdminUser admin = adminUserRepository.findById(me.getId()).orElseThrow();
        String status = admin.getOnboardingStatus();
        if (status == null) {
            throw new MARequestException("There is no set-up to save for this account");
        }
        if (AdminUser.ONBOARDING_PENDING.equals(status)) {
            if (body.step() != null) {
                admin.setOnboardingStep(Math.min(body.step(), AdminUser.ONBOARDING_LAST_STEP));
            }
            if (body.donationsLater() != null) {
                admin.setOnboardingDonationsLater(body.donationsLater());
            }
            if (body.status() != null) {
                admin.setOnboardingStatus(body.status());
            }
            adminUserRepository.save(admin);
        }
        return AdminUserResponse.OnboardingView.of(admin);
    }

    /** The new password signs out every other session; this one ({@code keepRefreshToken}) stays. */
    @Transactional
    public void changePassword(AdminUser me, AccountRequests.Password p, String keepRefreshToken) {
        AdminUser admin = adminUserRepository.findById(me.getId()).orElseThrow();
        if (!passwordEncoder.matches(p.currentPassword(), admin.getPasswordHash())) {
            throw MARequestException.forField("currentPassword", "That isn’t your current password");
        }
        String next = p.newPassword();
        if (next.length() < 8 || next.chars().noneMatch(Character::isDigit)) {
            throw MARequestException.forField("newPassword", "Use 8 or more characters with at least one number");
        }
        if (passwordEncoder.matches(next, admin.getPasswordHash())) {
            throw MARequestException.forField("newPassword", "Choose a password you haven’t just used");
        }
        admin.setPasswordHash(passwordEncoder.encode(next));
        admin.passwordChosen(LocalDateTime.now());
        adminUserRepository.save(admin);
        LocalDateTime now = LocalDateTime.now();
        if (keepRefreshToken != null && !keepRefreshToken.isBlank()) {
            refreshTokenRepository.revokeOthers(admin.getId(), keepRefreshToken, now);
        } else {
            refreshTokenRepository.revokeAllTokensByUserId(admin.getId(), now);
        }
        emailService.send(admin.getEmail(), "Your Masjid Guide password was changed", """
                Assalamu alaikum %s,

                Your password was just changed, and you were signed out on your other devices.
                If this wasn't you, reset your password straight away from the sign-in page and contact us.

                Masjid Guide
                """.formatted(admin.getFullName()),
                BrandedEmail.passwordChanged(admin.getFullName(), consoleUrl));
        log.info("Password changed from My account for admin {}", admin.getId());
    }

    @Transactional
    public AccountView invite(AdminUser me, AccountRequests.Invite r) {
        roles.requireOwner(me);
        Masjid masjid = currentMasjid.get();
        MasjidRole role = r.role() == null ? MasjidRole.admin : r.role();
        String email = r.email().trim().toLowerCase(Locale.ROOT);
        AdminUser existing = adminUserRepository.findByEmail(email).orElse(null);
        if (existing != null && membershipRepository.existsByAdminUserIdAndMasjidId(existing.getId(), masjid.getId())) {
            throw MARequestException.forField("email", "This person is already an admin here");
        }
        AdminUser admin = existing != null ? existing : adminUserRepository.save(AdminUser.builder()
                .email(email)
                .username(username(email))
                .fullName(r.fullName().trim())
                // Unusable until they choose a password from the invitation.
                .passwordHash(passwordEncoder.encode(newToken()))
                .build());
        membershipRepository.save(AdminMasjidMembership.builder()
                .adminUserId(admin.getId()).masjidId(masjid.getId()).role(role).invitedBy(me.getId()).build());
        if (existing == null || existing.getLastLoginAt() == null) {
            passwordResetService.sendInvite(admin, masjid);
        } else {
            emailService.send(email, "You can now manage " + masjid.getName() + " on Masjid Guide", """
                    Assalamu alaikum %s,

                    %s added you as an admin of %s. Sign in with your usual email and password at %s

                    Masjid Guide
                    """.formatted(admin.getFullName(), me.getFullName(), masjid.getName(), consoleUrl),
                    BrandedEmail.addedToMasjid(admin.getFullName(), me.getFullName(), masjid.getName(), consoleUrl));
        }
        audit(me, "INVITE", admin, Map.of("email", email, "role", role.name()));
        log.info("Admin {} invited to masjid {} by {}", admin.getId(), masjid.getId(), me.getId());
        return view(me);
    }

    @Transactional
    public AccountView resend(AdminUser me, UUID adminId) {
        roles.requireOwner(me);
        AdminUser admin = memberAdmin(adminId);
        passwordResetService.sendInvite(admin, currentMasjid.get());
        return view(me);
    }

    /**
     * Removes an admin, or cancels an invite: they lose access to this masjid at
     * once (signed out, the invite link stops working). Not yourself, and never
     * the last admin.
     */
    @Transactional
    public AccountView remove(AdminUser me, UUID adminId) {
        roles.requireOwner(me);
        UUID masjidId = currentMasjid.id();
        if (adminId.equals(me.getId())) {
            throw MARequestException.forField("id", "You can’t remove yourself. Ask another admin, or contact support.");
        }
        AdminMasjidMembership m = membershipRepository.findByAdminUserIdAndMasjidId(adminId, masjidId)
                .orElseThrow(() -> new ResourceNotFoundException("That admin isn’t on this masjid"));
        if (membershipRepository.findByMasjidIdOrderByCreatedAtAsc(masjidId).size() <= 1) {
            throw MARequestException.forField("id", "The last admin can’t be removed");
        }
        if (m.getRole() == MasjidRole.owner && membershipRepository.countByMasjidIdAndRole(masjidId, MasjidRole.owner) <= 1) {
            throw MARequestException.forField("id", "The last owner can’t be removed. Make someone else an owner first.");
        }
        AdminUser admin = adminUserRepository.findById(adminId).orElseThrow();
        LocalDateTime now = LocalDateTime.now();
        membershipRepository.delete(m);
        refreshTokenRepository.revokeForMasjid(adminId, masjidId, now);
        boolean stillElsewhere = !membershipRepository.findByAdminUserId(adminId).isEmpty();
        if (!stillElsewhere) {
            tokenRepository.retireOpenTokens(adminId, now);
        }
        audit(me, "REMOVE", admin, Map.of("email", admin.getEmail()));
        log.info("Admin {} removed from masjid {} by {}", adminId, masjidId, me.getId());
        return view(me);
    }

    /** Undo for a cancelled invite: the same link works again, no new email. */
    @Transactional
    public AccountView restoreInvite(AdminUser me, UUID adminId) {
        roles.requireOwner(me);
        UUID masjidId = currentMasjid.id();
        AdminUser admin = adminUserRepository.findById(adminId)
                .orElseThrow(() -> new ResourceNotFoundException("That invite can’t be brought back"));
        if (!membershipRepository.existsByAdminUserIdAndMasjidId(adminId, masjidId)) {
            LocalDateTime now = LocalDateTime.now();
            List<PasswordResetToken> retired = tokenRepository.findByAdminUserIdAndPurposeAndUsedAtAfter(
                    adminId, PasswordResetToken.PURPOSE_INVITE, now.minus(UNDO_WINDOW));
            if (retired.isEmpty() && admin.getLastLoginAt() == null) {
                throw MARequestException.forField("id", "It’s too late to undo. Send a new invite instead.");
            }
            retired.forEach(t -> t.setUsedAt(null));
            tokenRepository.saveAll(retired);
            membershipRepository.save(AdminMasjidMembership.builder()
                    .adminUserId(adminId).masjidId(masjidId).role(restoredRole(adminId)).invitedBy(me.getId()).build());
            audit(me, "RESTORE", admin, Map.of("email", admin.getEmail()));
        }
        return view(me);
    }

    /**
     * Makes an admin an owner, or an owner an admin. Owners only; the masjid
     * always keeps at least one owner, so the last one can't step down.
     */
    @Transactional
    public AccountView changeRole(AdminUser me, UUID adminId, MasjidRole role) {
        roles.requireOwner(me);
        UUID masjidId = currentMasjid.id();
        AdminMasjidMembership m = membershipRepository.findByAdminUserIdAndMasjidId(adminId, masjidId)
                .orElseThrow(() -> new ResourceNotFoundException("That admin isn’t on this masjid"));
        if (m.getRole() == role) {
            return view(me);
        }
        if (m.getRole() == MasjidRole.owner && membershipRepository.countByMasjidIdAndRole(masjidId, MasjidRole.owner) <= 1) {
            throw MARequestException.forField("role", "A masjid needs at least one owner. Make someone else an owner first.");
        }
        MasjidRole before = m.getRole();
        m.setRole(role);
        membershipRepository.save(m);
        AdminUser admin = adminUserRepository.findById(adminId).orElseThrow();
        audit(me, "ROLE_CHANGE", admin, Map.of("email", admin.getEmail(), "from", before.name(), "to", role.name(),
                "type", "admin_change", "summary", "Made " + admin.getEmail() + " " + (role == MasjidRole.owner ? "an owner" : "an admin")));
        log.info("Admin {} is now {} of masjid {} (by {})", adminId, role, masjidId, me.getId());
        return view(me);
    }

    // ── Helpers ──

    /** The role an undone invite comes back with: the one it was sent with. */
    private MasjidRole restoredRole(UUID adminId) {
        return auditLogRepository.findFirstByEntityIdAndActionOrderByCreatedAtDesc(adminId, "INVITE")
                .map(l -> l.getNewValues() == null ? null : l.getNewValues().get("role"))
                .filter(r -> MasjidRole.owner.name().equals(String.valueOf(r)))
                .map(r -> MasjidRole.owner)
                .orElse(MasjidRole.admin);
    }

    private AccountView.Admin adminOf(AdminUser a, AdminMasjidMembership m, AdminUser me, LocalDateTime now) {
        String status = "active";
        LocalDateTime invitedAt = null;
        if (a.getLastLoginAt() == null) {
            PasswordResetToken invite = tokenRepository
                    .findFirstByAdminUserIdAndPurposeOrderByCreatedAtDesc(a.getId(), PasswordResetToken.PURPOSE_INVITE)
                    .orElse(null);
            if (invite != null && invite.getUsedAt() == null) {
                status = invite.isUsable(now) ? "invited" : "expired";
                invitedAt = invite.getCreatedAt();
            }
        }
        return new AccountView.Admin(a.getId(), a.getFullName(), a.getEmail(), a.getLastLoginAt(), status, invitedAt,
                a.getId().equals(me.getId()), m.getRole());
    }

    private AdminUser memberAdmin(UUID adminId) {
        if (!membershipRepository.existsByAdminUserIdAndMasjidId(adminId, currentMasjid.id())) {
            throw new ResourceNotFoundException("That admin isn’t on this masjid");
        }
        return adminUserRepository.findById(adminId).orElseThrow();
    }

    private static String pendingEmail(AdminUser a, LocalDateTime now) {
        return a.getPendingEmail() != null && a.getPendingEmailExpiresAt() != null && now.isBefore(a.getPendingEmailExpiresAt())
                ? a.getPendingEmail() : null;
    }

    private void audit(AdminUser by, String action, AdminUser target, Map<String, Object> values) {
        auditLogRepository.save(AuditLog.builder()
                .masjidId(currentMasjid.id())
                .user(by)
                .action(action)
                .entityType("admin_user")
                .entityId(target.getId())
                .newValues(values)
                .build());
    }

    private String username(String email) {
        String base = email.split("@")[0].replaceAll("[^a-z0-9._-]", "");
        if (base.isEmpty()) base = "admin";
        if (base.length() > 40) base = base.substring(0, 40);
        String candidate = base;
        int n = 1;
        while (adminUserRepository.findByUsername(candidate).isPresent()) {
            candidate = base + (++n);
        }
        return candidate;
    }

    private static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String hash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

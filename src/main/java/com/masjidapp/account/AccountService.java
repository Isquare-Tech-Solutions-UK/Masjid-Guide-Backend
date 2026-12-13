package com.masjidapp.account;

import com.masjidapp.dto.response.AdminUserResponse;
import com.masjidapp.email.BrandedEmail;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.AuditLog;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.PasswordResetToken;
import com.masjidapp.exception.LinkException;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.exception.TokenExpiredException;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.AuditLogRepository;
import com.masjidapp.repository.MasjidRepository;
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
import java.util.Comparator;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * My account (Figma 11.03–11.11, MG-227). Each admin is an owner or an admin of the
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
    private final AdminInvites invites;
    private final MasjidRepository masjidRepository;

    @Value("${app.links.console-url:https://admin.masjidguide.com}")
    private String consoleUrl;

    @Transactional(readOnly = true)
    public AccountView view(AdminUser me) {
        return view(me, null);
    }

    private AccountView view(AdminUser me, AccountView.Invited invited) {
        LocalDateTime now = LocalDateTime.now();
        AdminUser fresh = adminUserRepository.findById(me.getId()).orElse(me);
        return new AccountView(new AccountView.Me(fresh.getId(), fresh.getFullName(), fresh.getMobile(), fresh.getEmail(),
                pendingEmail(fresh, now), pendingEmailExpiresAt(fresh, now), roles.roleOf(fresh.getId())),
                invites.admins(currentMasjid.id(), me.getId()), invited);
    }

    /** Every masjid the admin can manage, by name, with the one this session is for marked (MG-230). */
    @Transactional(readOnly = true)
    public List<AccountView.MyMasjid> myMasjids(AdminUser me) {
        UUID current = currentMasjid.id();
        return membershipRepository.findByAdminUserId(me.getId()).stream()
                .map(m -> masjidRepository.findById(m.getMasjidId())
                        .filter(Masjid::isActive)
                        .map(x -> new AccountView.MyMasjid(x.getId(), x.getSlug(), x.getName(), m.getRole(), x.getId().equals(current)))
                        .orElse(null))
                .filter(java.util.Objects::nonNull)
                .sorted(Comparator.comparing(AccountView.MyMasjid::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    @Transactional
    public AccountView updateDetails(AdminUser me, AccountRequests.Details d) {
        AdminUser admin = adminUserRepository.findById(me.getId()).orElseThrow();
        admin.setFullName(d.fullName().trim());
        admin.setMobile(com.masjidapp.validation.UkFormats.normalizePhone(d.mobile()));
        String email = d.email().trim().toLowerCase(Locale.ROOT);
        if (email.equals(admin.getEmail())) {
            // Typed the current email back: any change waiting for its link is dropped.
            clearPendingEmail(admin);
        } else if (!email.equals(pendingEmail(admin, LocalDateTime.now()))) {
            if (adminUserRepository.findByEmail(email).filter(other -> !other.getId().equals(admin.getId())).isPresent()) {
                throw MARequestException.forField("email", "That email is used by another account");
            }
            sendEmailConfirmation(admin, email);
            log.info("Email change requested for admin {}", admin.getId());
        }
        adminUserRepository.save(admin);
        return view(admin);
    }

    /** A new link for the email change waiting to be confirmed; the old link stops working (MG-233). */
    @Transactional
    public AccountView resendEmailConfirmation(AdminUser me) {
        AdminUser admin = adminUserRepository.findById(me.getId()).orElseThrow();
        String pending = admin.getPendingEmail();
        if (pending == null) {
            throw new MARequestException("There’s no email change waiting to be confirmed");
        }
        if (adminUserRepository.findByEmail(pending).filter(other -> !other.getId().equals(admin.getId())).isPresent()) {
            throw MARequestException.forField("email", "That email is used by another account");
        }
        sendEmailConfirmation(admin, pending);
        adminUserRepository.save(admin);
        log.info("Email change link sent again for admin {}", admin.getId());
        return view(admin);
    }

    /** Drops the email change waiting to be confirmed: its link stops working, the email stays as it is (MG-233). */
    @Transactional
    public AccountView cancelEmailChange(AdminUser me) {
        AdminUser admin = adminUserRepository.findById(me.getId()).orElseThrow();
        clearPendingEmail(admin);
        adminUserRepository.save(admin);
        log.info("Email change cancelled for admin {}", admin.getId());
        return view(admin);
    }

    private void sendEmailConfirmation(AdminUser admin, String email) {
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
    }

    private static void clearPendingEmail(AdminUser admin) {
        admin.setPendingEmail(null);
        admin.setPendingEmailTokenHash(null);
        admin.setPendingEmailExpiresAt(null);
    }

    /**
     * From the link in the confirmation email: the new address replaces the old
     * one, and the old address is told (MG-233). The link's hash is kept, so
     * opening it again answers "already confirmed" (LINK_USED) rather than
     * "invalid"; an unknown or cancelled link is LINK_INVALID, an old one
     * TOKEN_EXPIRED.
     */
    @Transactional
    public void confirmEmail(String token) {
        LocalDateTime now = LocalDateTime.now();
        AdminUser admin = adminUserRepository.findByPendingEmailTokenHash(hash(token))
                .orElseThrow(() -> new LinkException(LinkException.INVALID, "This link isn’t valid"));
        if (admin.getPendingEmail() == null) {
            throw new LinkException(LinkException.USED, "This email is already confirmed");
        }
        if (admin.getPendingEmailExpiresAt() == null || !now.isBefore(admin.getPendingEmailExpiresAt())) {
            throw new TokenExpiredException("This link has expired");
        }
        if (adminUserRepository.findByEmail(admin.getPendingEmail()).filter(o -> !o.getId().equals(admin.getId())).isPresent()) {
            throw new LinkException(LinkException.INVALID, "That email is now used by another account");
        }
        String old = admin.getEmail();
        admin.setEmail(admin.getPendingEmail());
        admin.setPendingEmail(null);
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
        PasswordPolicy.require("newPassword", next);
        if (passwordEncoder.matches(next, admin.getPasswordHash())) {
            throw MARequestException.forField("newPassword", "Choose a password you haven’t just used");
        }
        // Swapping a temporary password from our team for their own isn't a change to warn about (MG-232).
        boolean firstPassword = admin.isMustChangePassword();
        admin.setPasswordHash(passwordEncoder.encode(next));
        admin.passwordChosen(LocalDateTime.now());
        adminUserRepository.save(admin);
        LocalDateTime now = LocalDateTime.now();
        if (keepRefreshToken != null && !keepRefreshToken.isBlank()) {
            refreshTokenRepository.revokeOthers(admin.getId(), keepRefreshToken, now);
        } else {
            refreshTokenRepository.revokeAllTokensByUserId(admin.getId(), now);
        }
        if (firstPassword) {
            log.info("First password chosen for admin {}", admin.getId());
            return;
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

    /** Owners only. Someone who already has a login is added rather than invited (MG-230). */
    @Transactional
    public AccountView invite(AdminUser me, AccountRequests.Invite r) {
        roles.requireOwner(me);
        AdminInvites.Invited done = invites.invite(currentMasjid.get(), r.fullName(), r.email(), r.role(), me, me.getFullName());
        return view(me, new AccountView.Invited(done.admin().getId(), done.admin().getFullName(), done.admin().getEmail(),
                done.existingLogin()));
    }

    @Transactional
    public AccountView resend(AdminUser me, UUID adminId) {
        roles.requireOwner(me);
        invites.resend(currentMasjid.get(), adminId);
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
        invites.remove(currentMasjid.id(), adminId, me);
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

    private static String pendingEmail(AdminUser a, LocalDateTime now) {
        return a.getPendingEmail() != null && a.getPendingEmailExpiresAt() != null && now.isBefore(a.getPendingEmailExpiresAt())
                ? a.getPendingEmail() : null;
    }

    private static java.time.Instant pendingEmailExpiresAt(AdminUser a, LocalDateTime now) {
        return pendingEmail(a, now) != null
                ? a.getPendingEmailExpiresAt().atZone(java.time.ZoneId.systemDefault()).toInstant() : null;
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

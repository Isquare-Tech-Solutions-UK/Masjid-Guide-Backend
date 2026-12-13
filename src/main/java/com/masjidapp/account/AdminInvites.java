package com.masjidapp.account;

import com.masjidapp.email.BrandedEmail;
import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.AuditLog;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidRole;
import com.masjidapp.entity.PasswordResetToken;
import com.masjidapp.exception.MARequestException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.AuditLogRepository;
import com.masjidapp.repository.PasswordResetTokenRepository;
import com.masjidapp.repository.RefreshTokenRepository;
import com.masjidapp.service.PasswordResetService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Who can sign in to a masjid (MG-228 to MG-230): inviting, resending and
 * removing admins. Used by an owner in My account and by our team in MG
 * Console, so both behave the same.
 * <ul>
 *   <li>Someone new gets an account and a 7-day link to choose a password.</li>
 *   <li>Someone who already has a Masjid Guide login is just added: they keep
 *       their password and get a "you can now manage" email.</li>
 * </ul>
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class AdminInvites {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AdminUserRepository adminUserRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordResetService passwordResetService;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;

    @Value("${app.links.console-url:https://admin.masjidguide.com}")
    private String consoleUrl;

    /**
     * @param admin         the person now on the masjid
     * @param existingLogin they already had a login, so they were added rather than invited
     */
    public record Invited(AdminUser admin, boolean existingLogin) {
    }

    /** Whether someone can already sign in: they chose a password, have a temporary one, or signed in before. */
    public static boolean hasLogin(AdminUser a) {
        return a.getLastLoginAt() != null || a.getPasswordSetAt() != null || a.isMustChangePassword();
    }

    /**
     * Adds someone as an admin of {@code masjid}.
     *
     * @param by     who is adding them (an owner, or our team's staff login)
     * @param byName how the email names who added them
     */
    @Transactional
    public Invited invite(Masjid masjid, String fullName, String rawEmail, MasjidRole role, AdminUser by, String byName) {
        String email = rawEmail.trim().toLowerCase(Locale.ROOT);
        MasjidRole asRole = role == null ? MasjidRole.admin : role;
        AdminUser existing = adminUserRepository.findByEmail(email).orElse(null);
        if (existing != null && membershipRepository.existsByAdminUserIdAndMasjidId(existing.getId(), masjid.getId())) {
            throw MARequestException.forField("email", "This person is already an admin here");
        }
        if (existing != null && !existing.isActive()) {
            throw MARequestException.forField("email", "This login is switched off. Contact Masjid Guide support.");
        }
        AdminUser admin = existing != null ? existing : adminUserRepository.save(AdminUser.builder()
                .email(email)
                .username(username(email))
                .fullName(fullName.trim())
                // Unusable until they choose a password from the invitation.
                .passwordHash(passwordEncoder.encode(newToken()))
                .build());
        membershipRepository.save(AdminMasjidMembership.builder()
                .adminUserId(admin.getId()).masjidId(masjid.getId()).role(asRole)
                .invitedBy(by == null ? null : by.getId()).build());

        boolean existingLogin = existing != null && hasLogin(existing);
        if (existingLogin) {
            emailService.send(email, "You can now manage " + masjid.getName() + " on Masjid Guide", """
                    Assalamu alaikum %s,

                    %s added you as an admin of %s. Sign in with your usual email and password at %s
                    and choose %s from the list of your masjids.

                    Masjid Guide
                    """.formatted(admin.getFullName(), byName, masjid.getName(), consoleUrl, masjid.getName()),
                    BrandedEmail.addedToMasjid(admin.getFullName(), byName, masjid.getName(), consoleUrl));
        } else {
            passwordResetService.sendInvite(admin, masjid);
        }
        audit(masjid.getId(), by, "INVITE", admin, Map.of("email", email, "role", asRole.name(),
                "outcome", existingLogin ? "added" : "invited"));
        log.info("Admin {} {} to masjid {} by {}", admin.getId(), existingLogin ? "added" : "invited", masjid.getId(),
                by == null ? "system" : by.getId());
        return new Invited(admin, existingLogin);
    }

    /** A fresh 7-day invite; the old link stops working. Only for someone who hasn't got a login yet. */
    @Transactional
    public AdminUser resend(Masjid masjid, UUID adminId) {
        AdminUser admin = memberOf(masjid.getId(), adminId);
        if (hasLogin(admin)) {
            throw MARequestException.forField("id", admin.getFullName() + " already has a login. They can sign in as usual.");
        }
        passwordResetService.sendInvite(admin, masjid);
        return admin;
    }

    /**
     * Removes an admin, or cancels an invite: they lose access to the masjid at
     * once (signed out, the invite link stops working). Never yourself, the last
     * admin or the last owner.
     */
    @Transactional
    public AdminUser remove(UUID masjidId, UUID adminId, AdminUser by) {
        if (by != null && adminId.equals(by.getId())) {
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
        if (membershipRepository.findByAdminUserId(adminId).isEmpty()) {
            tokenRepository.retireOpenTokens(adminId, now);
        }
        audit(masjidId, by, "REMOVE", admin, Map.of("email", admin.getEmail()));
        log.info("Admin {} removed from masjid {} by {}", adminId, masjidId, by == null ? "system" : by.getId());
        return admin;
    }

    /** Everyone who can sign in to the masjid, oldest first; {@code meId} is marked as "you". */
    @Transactional(readOnly = true)
    public List<AccountView.Admin> admins(UUID masjidId, UUID meId) {
        LocalDateTime now = LocalDateTime.now();
        List<AccountView.Admin> admins = new ArrayList<>();
        for (AdminMasjidMembership m : membershipRepository.findByMasjidIdOrderByCreatedAtAsc(masjidId)) {
            adminUserRepository.findById(m.getAdminUserId()).ifPresent(a -> admins.add(adminOf(a, m, meId, now)));
        }
        return admins;
    }

    /**
     * active once they can sign in; invited while their link works; expired
     * when the link ran out before they used it.
     */
    private AccountView.Admin adminOf(AdminUser a, AdminMasjidMembership m, UUID meId, LocalDateTime now) {
        String status = "active";
        LocalDateTime invitedAt = null;
        if (!hasLogin(a)) {
            PasswordResetToken invite = tokenRepository
                    .findFirstByAdminUserIdAndPurposeOrderByCreatedAtDesc(a.getId(), PasswordResetToken.PURPOSE_INVITE)
                    .orElse(null);
            if (invite != null && invite.getUsedAt() == null) {
                status = invite.isUsable(now) ? "invited" : "expired";
                invitedAt = invite.getCreatedAt();
            }
        }
        return new AccountView.Admin(a.getId(), a.getFullName(), a.getEmail(), a.getLastLoginAt(), status, invitedAt,
                a.getId().equals(meId), m.getRole());
    }

    private AdminUser memberOf(UUID masjidId, UUID adminId) {
        if (!membershipRepository.existsByAdminUserIdAndMasjidId(adminId, masjidId)) {
            throw new ResourceNotFoundException("That admin isn’t on this masjid");
        }
        return adminUserRepository.findById(adminId).orElseThrow();
    }

    private void audit(UUID masjidId, AdminUser by, String action, AdminUser target, Map<String, Object> values) {
        auditLogRepository.save(AuditLog.builder()
                .masjidId(masjidId)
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
}

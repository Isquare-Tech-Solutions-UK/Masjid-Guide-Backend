package com.masjidapp.service.impl;

import com.masjidapp.email.EmailService;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.PasswordResetToken;
import com.masjidapp.exception.TokenExpiredException;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.PasswordResetTokenRepository;
import com.masjidapp.repository.RefreshTokenRepository;
import com.masjidapp.service.PasswordResetService;
import com.masjidapp.tenant.TenantContext;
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
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

@Service
@RequiredArgsConstructor
@Slf4j
public class PasswordResetServiceImpl implements PasswordResetService {

    static final Duration RESET_VALIDITY = Duration.ofHours(1);
    static final Duration INVITE_VALIDITY = Duration.ofDays(7);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AdminUserRepository adminUserRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final MasjidRepository masjidRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final Clock clock;

    /** Where a masjid's admins open the console; {slug} is replaced. */
    @Value("${app.links.console-url:https://{slug}.masjidguide.com/admin}")
    private String consoleUrlTemplate;

    @Override
    @Transactional
    public void requestReset(String email) {
        Masjid masjid = masjidRepository.findById(TenantContext.requireMasjidId()).orElse(null);
        AdminUser admin = adminUserRepository.findByEmail(email).orElse(null);
        if (masjid == null || admin == null || !admin.isActive()
                || !membershipRepository.existsByAdminUserIdAndMasjidId(admin.getId(), masjid.getId())) {
            log.info("Password reset requested for an email that is not an admin of this masjid");
            return;
        }
        String link = createLink(admin, masjid, PasswordResetToken.PURPOSE_RESET, RESET_VALIDITY);
        emailService.send(admin.getEmail(), "Reset your " + masjid.getName() + " admin password",
                """
                Assalamu alaikum %s,

                Someone asked to reset the password for your %s admin account.
                Choose a new password here (the link works for one hour):

                %s

                If this wasn't you, ignore this email: your password stays the same.

                Masjid Guide
                """.formatted(admin.getFullName(), masjid.getName(), link));
    }

    @Override
    @Transactional
    public void sendInvite(AdminUser admin, Masjid masjid) {
        String link = createLink(admin, masjid, PasswordResetToken.PURPOSE_INVITE, INVITE_VALIDITY);
        emailService.send(admin.getEmail(), "Your " + masjid.getName() + " admin account on Masjid Guide",
                """
                Assalamu alaikum %s,

                An admin account has been created for you to manage %s on Masjid Guide.
                Choose your password here (the link works for 7 days):

                %s

                Then sign in at %s

                Masjid Guide
                """.formatted(admin.getFullName(), masjid.getName(), link, consoleUrl(masjid)));
    }

    @Override
    @Transactional
    public void resetPassword(String token, String newPassword) {
        LocalDateTime now = LocalDateTime.now(clock);
        PasswordResetToken resetToken = tokenRepository.findByTokenHash(hash(token))
                .filter(t -> t.isUsable(now))
                .orElseThrow(() -> new TokenExpiredException("This link is invalid or has expired"));
        AdminUser admin = adminUserRepository.findById(resetToken.getAdminUserId())
                .orElseThrow(() -> new TokenExpiredException("This link is invalid or has expired"));

        admin.setPasswordHash(passwordEncoder.encode(newPassword));
        admin.setFailedLoginAttempts(0);
        admin.setLockedUntil(null);
        adminUserRepository.save(admin);

        tokenRepository.retireOpenTokens(admin.getId(), now);
        refreshTokenRepository.revokeAllTokensByUserId(admin.getId(), now);
        log.info("Password set from a {} link for admin {}", resetToken.getPurpose(), admin.getId());
    }

    private String createLink(AdminUser admin, Masjid masjid, String purpose, Duration validity) {
        LocalDateTime now = LocalDateTime.now(clock);
        tokenRepository.retireOpenTokens(admin.getId(), now);

        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokenRepository.save(PasswordResetToken.builder()
                .adminUserId(admin.getId())
                .tokenHash(hash(token))
                .purpose(purpose)
                .expiresAt(now.plus(validity))
                .build());
        return consoleUrl(masjid) + "/reset-password?token=" + token;
    }

    private String consoleUrl(Masjid masjid) {
        return consoleUrlTemplate.replace("{slug}", masjid.getSlug()).replaceAll("/+$", "");
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }
}

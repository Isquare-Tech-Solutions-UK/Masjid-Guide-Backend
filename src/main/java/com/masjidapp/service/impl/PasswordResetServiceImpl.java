package com.masjidapp.service.impl;

import com.masjidapp.dto.response.ResetLinkResponse;
import com.masjidapp.email.BrandedEmail;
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
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
public class PasswordResetServiceImpl implements PasswordResetService {

    static final Duration RESET_VALIDITY = Duration.ofMinutes(30);
    static final Duration INVITE_VALIDITY = Duration.ofDays(7);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final com.masjidapp.demo.live.LiveDemoProperties liveDemoProperties;
    private final AdminUserRepository adminUserRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final MasjidRepository masjidRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final Clock clock;

    /**
     * The admin console. One shared address (admin.masjidguide.com) where
     * admins land on their own masjid. A {slug} in it is replaced, should a
     * per-masjid address ever be used.
     */
    @Value("${app.links.console-url:https://admin.masjidguide.com}")
    private String consoleUrlTemplate;

    @Override
    @Transactional
    public void requestReset(String email) {
        if (liveDemoProperties.isDemoEmail(email)) {
            log.info("Password reset ignored for the live demo login");
            return;
        }
        AdminUser admin = adminUserRepository.findByEmail(email).filter(AdminUser::isActive).orElse(null);
        if (admin == null) {
            log.info("Password reset requested for an email that is not an active admin");
            return;
        }
        // On a masjid's own address only its admins get a link; on the shared
        // console any admin with an active masjid does.
        List<Masjid> masjids = membershipRepository.findByAdminUserId(admin.getId()).stream()
                .map(m -> masjidRepository.findById(m.getMasjidId()).orElse(null))
                .filter(m -> m != null && m.isActive())
                .filter(m -> TenantContext.currentMasjidId().map(m.getId()::equals).orElse(true))
                .toList();
        if (masjids.isEmpty()) {
            log.info("Password reset requested for an admin with no active masjid here");
            return;
        }
        Masjid masjid = masjids.size() == 1 ? masjids.get(0) : null;
        String accountName = masjid != null ? masjid.getName() + " admin" : "Masjid Guide admin";

        String link = createLink(admin, masjid, PasswordResetToken.PURPOSE_RESET, RESET_VALIDITY);
        String html = BrandedEmail.resetPassword(admin.getFullName(), accountName, link,
                (int) RESET_VALIDITY.toMinutes());
        emailService.send(admin.getEmail(), "Reset your " + accountName + " password",
                """
                Assalamu alaikum %s,

                Someone asked to reset the password for your %s account.
                Choose a new password here (the link works for 30 minutes):

                %s

                If this wasn't you, ignore this email: your password stays the same.

                Masjid Guide
                """.formatted(admin.getFullName(), accountName, link), html);
    }

    @Override
    @Transactional
    public void sendInvite(AdminUser admin, Masjid masjid) {
        String link = createLink(admin, masjid, PasswordResetToken.PURPOSE_INVITE, INVITE_VALIDITY);
        String html = BrandedEmail.invite(admin.getFullName(), masjid.getName(), link, consoleUrl(masjid),
                (int) INVITE_VALIDITY.toDays());
        emailService.send(admin.getEmail(), "Your " + masjid.getName() + " admin account on Masjid Guide",
                """
                Assalamu alaikum %s,

                An admin account has been created for you to manage %s on Masjid Guide.
                Choose your password here (the link works for 7 days):

                %s

                Then sign in at %s

                Masjid Guide
                """.formatted(admin.getFullName(), masjid.getName(), link, consoleUrl(masjid)), html);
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
        admin.passwordChosen(now);
        admin.setFailedLoginAttempts(0);
        admin.setLockedUntil(null);
        adminUserRepository.save(admin);

        tokenRepository.retireOpenTokens(admin.getId(), now);
        refreshTokenRepository.revokeAllTokensByUserId(admin.getId(), now);
        log.info("Password set from a {} link for admin {}", resetToken.getPurpose(), admin.getId());
    }

    @Override
    @Transactional(readOnly = true)
    public ResetLinkResponse checkLink(String token) {
        PasswordResetToken link = tokenRepository.findByTokenHash(hash(token))
                .orElseThrow(() -> new TokenExpiredException("This link is invalid or has expired"));
        AdminUser admin = adminUserRepository.findById(link.getAdminUserId())
                .orElseThrow(() -> new TokenExpiredException("This link is invalid or has expired"));
        return ResetLinkResponse.builder()
                .email(admin.getEmail())
                .purpose(link.getPurpose())
                .expired(!link.isUsable(LocalDateTime.now(clock)))
                .build();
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
        String url = masjid != null ? consoleUrlTemplate.replace("{slug}", masjid.getSlug()) : consoleUrlTemplate;
        return url.replaceAll("/+$", "");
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

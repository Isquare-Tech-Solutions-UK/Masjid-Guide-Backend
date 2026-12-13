package com.masjidapp.service.impl;

import com.masjidapp.dto.request.LoginRequest;
import com.masjidapp.dto.response.AdminUserResponse;
import com.masjidapp.dto.response.LoginResponse;
import com.masjidapp.dto.response.RefreshTokenResponse;
import com.masjidapp.dto.response.MasjidRef;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.exception.MasjidChoiceRequiredException;
import com.masjidapp.entity.RefreshToken;
import com.masjidapp.exception.InvalidCredentialsException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.exception.TokenExpiredException;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.RefreshTokenRepository;
import com.masjidapp.security.JwtTokenProvider;
import com.masjidapp.security.LoginThrottle;
import com.masjidapp.service.AuthService;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class AuthServiceImpl implements AuthService {

    private final AuthenticationManager authenticationManager;
    private final LoginThrottle loginThrottle;
    private final AdminUserRepository adminUserRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final MasjidRepository masjidRepository;

    @Override
    @Transactional(noRollbackFor = {InvalidCredentialsException.class, com.masjidapp.exception.AccountLockedException.class})
    public LoginResponse login(LoginRequest request) {
        log.debug("Attempting login for email: {}", request.getEmail());

        // Find user by email, or by the username our team gave them (MG Console)
        String login = request.getEmail().trim();
        AdminUser adminUser = adminUserRepository.findByEmail(login)
                .or(() -> adminUserRepository.findByEmail(login.toLowerCase()))
                .or(() -> adminUserRepository.findByUsername(login.toLowerCase()))
                .orElse(null);
        if (adminUser == null) {
            throw loginThrottle.unknownEmail(request.getEmail());
        }

        // Paused after too many wrong passwords
        loginThrottle.checkNotLocked(adminUser);

        // Check if account is active
        if (!adminUser.isActive()) {
            throw new InvalidCredentialsException("Account is deactivated. Please contact administrator.");
        }

        try {
            // Authenticate using Spring Security
            authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(
                            adminUser.getEmail(),
                            request.getPassword()
                    )
            );
        } catch (BadCredentialsException e) {
            log.warn("Failed login attempt for email: {}", request.getEmail());
            throw loginThrottle.wrongPassword(adminUser);
        }

        // A temporary password from our team works for a limited time.
        if (adminUser.isMustChangePassword() && adminUser.getTempPasswordExpiresAt() != null
                && adminUser.getTempPasswordExpiresAt().isBefore(LocalDateTime.now())) {
            throw new InvalidCredentialsException(
                    "Your temporary password has expired. Ask the Masjid Guide team for a new one.");
        }

        // The admin must belong to the masjid this login is for (from the subdomain
        // or X-Masjid-Id). Same message as a wrong password: don't reveal which
        // masjids an email belongs to.
        Masjid masjid = chooseMasjid(adminUser, request.getMasjidId());

        // Create UserDetails for token generation
        UserDetails userDetails = User.builder()
                .username(adminUser.getEmail())
                .password(adminUser.getPasswordHash())
                .authorities(Collections.emptyList())
                .build();

        // Generate tokens
        String accessToken = jwtTokenProvider.generateAccessToken(userDetails, masjid.getId());
        String refreshTokenString = jwtTokenProvider.generateRefreshToken(userDetails);

        // Save refresh token to database
        saveRefreshToken(adminUser, masjid.getId(), refreshTokenString);

        // Update last login timestamp
        LocalDateTime now = LocalDateTime.now();
        adminUserRepository.updateLastLoginAt(adminUser.getId(), now);
        adminUserRepository.markFirstLogin(adminUser.getId(), now);

        log.info("Successful login for user: {}", adminUser.getEmail());

        return LoginResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshTokenString)  // Include for cookie setting
                .tokenType("Bearer")
                .expiresIn(jwtTokenProvider.getAccessTokenExpiration() / 1000) // Convert to seconds
                .user(withRole(AdminUserResponse.fromEntity(adminUser), adminUser.getId(), masjid.getId()))
                .masjid(MasjidRef.of(masjid))
                .build();
    }

    @Override
    @Transactional
    public RefreshTokenResponse refreshToken(String refreshTokenString) {
        log.debug("Attempting to refresh access token");

        // Find and validate refresh token
        RefreshToken refreshToken = refreshTokenRepository
                .findValidToken(refreshTokenString, LocalDateTime.now())
                .orElseThrow(() -> new TokenExpiredException("Invalid or expired refresh token"));

        AdminUser adminUser = refreshToken.getAdminUser();

        // Check if account is still active
        if (!adminUser.isActive()) {
            throw new InvalidCredentialsException("Account is deactivated");
        }

        Masjid masjid = sessionMasjid(adminUser, refreshToken.getMasjidId());

        // Create UserDetails for token generation
        UserDetails userDetails = User.builder()
                .username(adminUser.getEmail())
                .password(adminUser.getPasswordHash())
                .authorities(Collections.emptyList())
                .build();

        // Generate new access token
        String newAccessToken = jwtTokenProvider.generateAccessToken(userDetails, masjid.getId());

        log.debug("Access token refreshed for user: {}", adminUser.getEmail());

        return RefreshTokenResponse.builder()
                .accessToken(newAccessToken)
                .tokenType("Bearer")
                .expiresIn(jwtTokenProvider.getAccessTokenExpiration() / 1000)
                .masjid(MasjidRef.of(masjid))
                .build();
    }

    @Override
    @Transactional
    public void logout(UUID userId) {
        log.debug("Logging out user: {}", userId);

        // Revoke all refresh tokens for the user
        refreshTokenRepository.revokeAllTokensByUserId(userId, LocalDateTime.now());

        log.info("User logged out: {}", userId);
    }

    @Override
    @Transactional(readOnly = true)
    public AdminUserResponse getCurrentUser(UUID userId) {
        AdminUser adminUser = adminUserRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        UUID masjidId = com.masjidapp.tenant.TenantContext.currentMasjidId().orElse(null);
        AdminUserResponse response = AdminUserResponse.fromEntity(adminUser);
        return masjidId == null ? response : withRole(response, userId, masjidId);
    }

    /** Adds the admin's role at the session's masjid. */
    private AdminUserResponse withRole(AdminUserResponse response, UUID adminId, UUID masjidId) {
        membershipRepository.findByAdminUserIdAndMasjidId(adminId, masjidId)
                .ifPresent(m -> response.setMasjidRole(m.getRole()));
        return response;
    }

    @Override
    @Transactional
    public LoginResponse switchMasjid(UUID userId, UUID masjidId, String currentRefreshToken) {
        AdminUser adminUser = adminUserRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));
        if (!adminUser.isActive()) {
            throw new InvalidCredentialsException("Account is deactivated");
        }
        Masjid masjid = masjidRepository.findById(masjidId)
                .filter(Masjid::isActive)
                .filter(m -> membershipRepository.existsByAdminUserIdAndMasjidId(userId, m.getId()))
                .orElseThrow(() -> new ResourceNotFoundException("You aren’t an admin of that masjid"));

        UserDetails userDetails = User.builder()
                .username(adminUser.getEmail())
                .password(adminUser.getPasswordHash())
                .authorities(Collections.emptyList())
                .build();
        String accessToken = jwtTokenProvider.generateAccessToken(userDetails, masjid.getId());
        String refreshTokenString = jwtTokenProvider.generateRefreshToken(userDetails);
        saveRefreshToken(adminUser, masjid.getId(), refreshTokenString);

        // The old session's refresh token is for the other masjid: retire it.
        if (currentRefreshToken != null && !currentRefreshToken.isBlank()) {
            refreshTokenRepository.findByToken(currentRefreshToken)
                    .filter(t -> t.getAdminUser().getId().equals(userId) && !t.isRevoked())
                    .ifPresent(t -> {
                        t.setRevoked(true);
                        t.setRevokedAt(LocalDateTime.now());
                        refreshTokenRepository.save(t);
                    });
        }
        log.info("Admin {} switched to masjid {}", userId, masjid.getId());

        return LoginResponse.builder()
                .accessToken(accessToken)
                .refreshToken(refreshTokenString)
                .tokenType("Bearer")
                .expiresIn(jwtTokenProvider.getAccessTokenExpiration() / 1000)
                .user(withRole(AdminUserResponse.fromEntity(adminUser), adminUser.getId(), masjid.getId()))
                .masjid(MasjidRef.of(masjid))
                .build();
    }

    /**
     * The masjid this sign-in is for.
     * <ul>
     *   <li>On a masjid's own address (or with X-Masjid-Id): that masjid.</li>
     *   <li>On the shared console: the masjid named in the request, or the
     *       admin's only masjid. With several and none named, the admin is asked
     *       to choose (409 MASJID_CHOICE_REQUIRED).</li>
     * </ul>
     * Same error as a wrong password whenever the admin does not belong, so a
     * sign-in never reveals which masjids an email belongs to.
     */
    private Masjid chooseMasjid(AdminUser adminUser, UUID requested) {
        UUID fromRequest = TenantContext.currentMasjidId().orElse(null);
        if (fromRequest != null && requested != null && !fromRequest.equals(requested)) {
            throw new InvalidCredentialsException("Invalid email or password");
        }
        UUID named = fromRequest != null ? fromRequest : requested;

        List<Masjid> masjids = membershipRepository.findByAdminUserId(adminUser.getId()).stream()
                .map(m -> masjidRepository.findById(m.getMasjidId()).orElse(null))
                .filter(m -> m != null && m.isActive())
                .sorted(Comparator.comparing(Masjid::getName))
                .toList();

        if (named != null) {
            return masjids.stream().filter(m -> m.getId().equals(named)).findFirst()
                    .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));
        }
        if (masjids.isEmpty()) {
            log.warn("Admin {} has no active masjid", adminUser.getId());
            throw new InvalidCredentialsException("Invalid email or password");
        }
        if (masjids.size() > 1) {
            throw new MasjidChoiceRequiredException(masjids.stream().map(MasjidRef::of).toList());
        }
        return masjids.get(0);
    }

    /** The masjid of a refresh token's session, if the admin still belongs to it and it is active. */
    private Masjid sessionMasjid(AdminUser adminUser, UUID masjidId) {
        String message = "Invalid or expired refresh token";
        if (masjidId == null) {
            throw new TokenExpiredException(message);
        }
        UUID fromRequest = TenantContext.currentMasjidId().orElse(null);
        if (fromRequest != null && !fromRequest.equals(masjidId)) {
            throw new TokenExpiredException(message);
        }
        if (!membershipRepository.existsByAdminUserIdAndMasjidId(adminUser.getId(), masjidId)) {
            throw new TokenExpiredException(message);
        }
        return masjidRepository.findById(masjidId)
                .filter(Masjid::isActive)
                .orElseThrow(() -> new TokenExpiredException(message));
    }

    /**
     * Save refresh token to database
     */
    private void saveRefreshToken(AdminUser adminUser, UUID masjidId, String token) {
        RefreshToken refreshToken = RefreshToken.builder()
                .token(token)
                .adminUser(adminUser)
                .masjidId(masjidId)
                .expiresAt(LocalDateTime.now().plusSeconds(jwtTokenProvider.getRefreshTokenExpiration() / 1000))
                .build();

        refreshTokenRepository.save(refreshToken);
    }

}

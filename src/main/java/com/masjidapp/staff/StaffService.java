package com.masjidapp.staff;

import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.AppMetaData;
import com.masjidapp.entity.AuditLog;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.exception.ConflictException;
import com.masjidapp.exception.InvalidCredentialsException;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.AppMetaDataRepository;
import com.masjidapp.repository.AuditLogRepository;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.SettingsRepository;
import com.masjidapp.security.JwtTokenProvider;
import com.masjidapp.service.PasswordResetService;
import com.masjidapp.tenant.TenancyProperties;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Sort;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Base64;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The staff console: iSquare staff sign in with no masjid and onboard masjids.
 * Everything here is platform-wide, so it runs as root with masjid ids set
 * explicitly, in one transaction per action.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StaffService {

    /** Donation causes every new masjid starts with. */
    static final List<String> DEFAULT_DONATION_CAUSES =
            List.of("General", "Masjid Development", "Education & Dawa'h", "Charity & Welfare");

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AuthenticationManager authenticationManager;
    private final JwtTokenProvider jwtTokenProvider;
    private final AdminUserRepository adminUserRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final MasjidRepository masjidRepository;
    private final SettingsRepository settingsRepository;
    private final AppMetaDataRepository appMetaDataRepository;
    private final AuditLogRepository auditLogRepository;
    private final PasswordResetService passwordResetService;
    private final PasswordEncoder passwordEncoder;
    private final TenancyProperties tenancyProperties;
    private final TransactionTemplate transactionTemplate;
    private final com.masjidapp.demo.live.LiveDemoProperties liveDemoProperties;
    private final com.masjidapp.security.LoginThrottle loginThrottle;

    /** How long a staff token lasts, and with "Keep me signed in". */
    @org.springframework.beans.factory.annotation.Value("${app.staff.token-hours:12}")
    private long staffTokenHours;

    @org.springframework.beans.factory.annotation.Value("${app.staff.remember-hours:168}")
    private long staffRememberHours;

    public record StaffToken(String accessToken, long expiresIn) {
    }

    /** Signs a team member in with their username or email. Remember keeps them signed in for longer. */
    public StaffToken login(String login, String password, boolean remember) {
        String key = login == null ? "" : login.trim().toLowerCase();
        AdminUser user = adminUserRepository.findByUsername(key)
                .or(() -> adminUserRepository.findByEmail(key))
                .filter(AdminUser::isPlatformStaff)
                .filter(AdminUser::isActive)
                .orElse(null);
        if (user == null) {
            throw loginThrottle.unknownEmail(key);
        }
        loginThrottle.checkNotLocked(user);
        try {
            authenticationManager.authenticate(new UsernamePasswordAuthenticationToken(user.getEmail(), password));
        } catch (AuthenticationException ex) {
            log.warn("Failed staff login");
            throw loginThrottle.wrongPassword(user);
        }
        long hours = remember ? staffRememberHours : staffTokenHours;
        String token = jwtTokenProvider.generateStaffAccessToken(User.builder()
                .username(user.getEmail())
                .password(user.getPasswordHash())
                .authorities(Collections.emptyList())
                .build(), hours * 3_600_000L);
        TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(status ->
                adminUserRepository.updateLastLoginAt(user.getId(), java.time.LocalDateTime.now())));
        log.info("Staff signed in: {}", user.getId());
        return new StaffToken(token, hours * 3600);
    }

    public List<MasjidSummary> listMasjids() {
        return TenantContext.runAsRoot(() -> masjidRepository.findAll(Sort.by("name")).stream()
                .map(MasjidSummary::of)
                .toList());
    }

    public OnboardingResult createMasjid(CreateMasjidRequest request, AdminUser staff, String ip, String userAgent) {
        String slug = request.slug().trim().toLowerCase();
        if (tenancyProperties.getReservedSubdomains().contains(slug)
                || (liveDemoProperties.enabled() && liveDemoProperties.slug().equalsIgnoreCase(slug))) {
            throw new IllegalArgumentException("'" + slug + "' is reserved and cannot be a masjid's address");
        }
        String timezone = StringUtils.hasText(request.timezone()) ? request.timezone().trim() : "Europe/London";
        try {
            ZoneId.of(timezone);
        } catch (DateTimeException ex) {
            throw new IllegalArgumentException("Unknown time zone: " + timezone);
        }

        record Created(Masjid masjid, AdminUser admin, boolean adminCreated) {
        }
        Created created = TenantContext.runAsRoot(() -> transactionTemplate.execute(status -> {
            if (masjidRepository.findBySlug(slug).isPresent()) {
                throw new ConflictException("The address '" + slug + "' is already taken");
            }
            Masjid masjid = masjidRepository.save(Masjid.builder()
                    .slug(slug)
                    .name(request.name().trim())
                    .timezone(timezone)
                    .build());
            UUID masjidId = masjid.getId();

            settingsRepository.save(MasjidSettings.builder().masjidId(masjidId).name(masjid.getName()).build());
            for (String cause : DEFAULT_DONATION_CAUSES) {
                appMetaDataRepository.save(AppMetaData.builder()
                        .masjidId(masjidId).moduleName("campaign_module").value(cause).build());
            }

            String email = request.adminEmail().trim().toLowerCase();
            AdminUser existing = adminUserRepository.findByEmail(email).orElse(null);
            AdminUser admin = existing != null ? existing : adminUserRepository.save(AdminUser.builder()
                    .email(email)
                    .username(username(email))
                    .fullName(request.adminFullName().trim())
                    // Unusable until the admin chooses a password from the invitation.
                    .passwordHash(passwordEncoder.encode(randomSecret()))
                    .build());
            membershipRepository.save(AdminMasjidMembership.builder()
                    .adminUserId(admin.getId())
                    .masjidId(masjidId)
                    .role(com.masjidapp.entity.MasjidRole.owner)
                    .build());

            Map<String, Object> values = new LinkedHashMap<>();
            values.put("slug", slug);
            values.put("name", masjid.getName());
            values.put("timezone", timezone);
            values.put("adminUserId", admin.getId());
            audit(masjidId, staff, "CREATE", masjidId, null, values, ip, userAgent);
            return new Created(masjid, admin, existing == null);
        }));

        // After the commit, so a failed onboarding never sends a link.
        if (created.adminCreated()) {
            passwordResetService.sendInvite(created.admin(), created.masjid());
        }
        log.info("Masjid onboarded: slug={}, by staff {}", slug, staff.getId());
        return new OnboardingResult(MasjidSummary.of(created.masjid()), created.admin().getId(),
                created.admin().getEmail(), created.adminCreated());
    }

    public MasjidSummary setStatus(UUID masjidId, String newStatus, AdminUser staff, String ip, String userAgent) {
        if (!Masjid.STATUS_ACTIVE.equals(newStatus) && !Masjid.STATUS_SUSPENDED.equals(newStatus)) {
            throw new IllegalArgumentException("Status must be 'active' or 'suspended'");
        }
        return TenantContext.runAsRoot(() -> transactionTemplate.execute(status -> {
            Masjid masjid = masjidRepository.findById(masjidId)
                    .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
            String oldStatus = masjid.getStatus();
            masjid.setStatus(newStatus);
            masjidRepository.save(masjid);
            audit(masjidId, staff, "UPDATE", masjidId, Map.of("status", oldStatus), Map.of("status", newStatus),
                    ip, userAgent);
            return MasjidSummary.of(masjid);
        }));
    }

    /** Sends a new invitation to an admin of the masjid (the old link stops working). */
    public void resendInvite(UUID masjidId, String email) {
        record Target(Masjid masjid, AdminUser admin) {
        }
        Target target = TenantContext.runAsRoot(() -> {
            Masjid masjid = masjidRepository.findById(masjidId)
                    .orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
            AdminUser admin = adminUserRepository.findByEmail(email.trim().toLowerCase())
                    .filter(a -> membershipRepository.existsByAdminUserIdAndMasjidId(a.getId(), masjidId))
                    .orElseThrow(() -> new ResourceNotFoundException("No admin with that email at this masjid"));
            return new Target(masjid, admin);
        });
        passwordResetService.sendInvite(target.admin(), target.masjid());
    }

    private void audit(UUID masjidId, AdminUser staff, String action, UUID entityId,
                       Map<String, Object> oldValues, Map<String, Object> newValues, String ip, String userAgent) {
        auditLogRepository.save(AuditLog.builder()
                .masjidId(masjidId)
                .user(staff)
                .action(action)
                .entityType("Masjid")
                .entityId(entityId)
                .oldValues(oldValues)
                .newValues(newValues)
                .ipAddress(ip)
                .userAgent(userAgent)
                .build());
    }

    private String username(String email) {
        String base = email.length() > 50 ? email.substring(0, 40) : email;
        if (base.equals(email) && !adminUserRepository.existsByUsername(base)) {
            return base;
        }
        return base.substring(0, Math.min(base.length(), 40)) + "-" + randomSecret().substring(0, 8);
    }

    private static String randomSecret() {
        byte[] bytes = new byte[24];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}

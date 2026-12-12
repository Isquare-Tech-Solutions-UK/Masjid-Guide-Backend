package com.masjidapp.tenant;

import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.MasjidRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;

/**
 * Creates the first admin of a masjid from environment variables, so a fresh
 * database can be signed in to before staff onboarding (MG-178) exists.
 * <p>
 * Does nothing unless APP_BOOTSTRAP_ADMIN_EMAIL and _PASSWORD are set. Never
 * changes an admin that already exists (only adds the missing membership).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BootstrapAdmin implements ApplicationRunner {

    private final AdminUserRepository adminUserRepository;
    private final MasjidRepository masjidRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;

    @Value("${app.bootstrap-admin.email:}")
    private String email;

    @Value("${app.bootstrap-admin.password:}")
    private String password;

    @Value("${app.bootstrap-admin.full-name:Masjid Admin}")
    private String fullName;

    @Value("${app.bootstrap-admin.masjid-slug:}")
    private String masjidSlug;

    @Value("${app.bootstrap-staff.email:}")
    private String staffEmail;

    @Value("${app.bootstrap-staff.password:}")
    private String staffPassword;

    @Override
    public void run(ApplicationArguments args) {
        if (StringUtils.hasText(staffEmail) && StringUtils.hasText(staffPassword)) {
            TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(status -> createStaffIfMissing()));
        }
        if (!StringUtils.hasText(email) || !StringUtils.hasText(password)) {
            return;
        }
        TenantContext.runAsRoot(() -> transactionTemplate.executeWithoutResult(status -> createIfMissing()));
    }

    /** The first iSquare staff login for the staff console (only created if the email is new). */
    private void createStaffIfMissing() {
        if (adminUserRepository.findByEmail(staffEmail).isPresent()) {
            return;
        }
        log.info("Creating bootstrap platform staff account");
        adminUserRepository.save(AdminUser.builder()
                .email(staffEmail)
                .username(staffEmail.length() > 50 ? staffEmail.substring(0, 50) : staffEmail)
                .fullName("Platform Staff")
                .passwordHash(passwordEncoder.encode(staffPassword))
                .platformStaff(true)
                .build());
    }

    private void createIfMissing() {
        if (!StringUtils.hasText(masjidSlug)) {
            log.warn("Bootstrap admin skipped: APP_BOOTSTRAP_ADMIN_MASJID_SLUG is not set");
            return;
        }
        Masjid masjid = masjidRepository.findBySlug(masjidSlug).orElse(null);
        if (masjid == null) {
            log.warn("Bootstrap admin skipped: no masjid with slug '{}'", masjidSlug);
            return;
        }
        AdminUser admin = adminUserRepository.findByEmail(email).orElseGet(() -> {
            log.info("Creating bootstrap admin for masjid '{}'", masjidSlug);
            return adminUserRepository.save(AdminUser.builder()
                    .email(email)
                    .username(email.length() > 50 ? email.substring(0, 50) : email)
                    .fullName(fullName)
                    .passwordHash(passwordEncoder.encode(password))
                    .build());
        });
        if (!membershipRepository.existsByAdminUserIdAndMasjidId(admin.getId(), masjid.getId())) {
            membershipRepository.save(AdminMasjidMembership.builder()
                    .adminUserId(admin.getId())
                    .masjidId(masjid.getId())
                    .role(membershipRepository.existsByMasjidIdAndRole(masjid.getId(), com.masjidapp.entity.MasjidRole.owner)
                            ? com.masjidapp.entity.MasjidRole.admin : com.masjidapp.entity.MasjidRole.owner)
                    .build());
        }
    }
}

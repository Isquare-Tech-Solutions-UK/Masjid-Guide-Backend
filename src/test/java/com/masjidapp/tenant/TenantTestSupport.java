package com.masjidapp.tenant;

import com.masjidapp.entity.AdminMasjidMembership;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.entity.MasjidSettings;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.repository.AdminUserRepository;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.repository.SettingsRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/** Creates masjids and admins for tests. Every name is unique per call. */
@Component
public class TenantTestSupport {

    public static final String PASSWORD = "Password123!";

    private final MasjidRepository masjidRepository;
    private final SettingsRepository settingsRepository;
    private final AdminUserRepository adminUserRepository;
    private final AdminMasjidMembershipRepository membershipRepository;
    private final PasswordEncoder passwordEncoder;

    TenantTestSupport(MasjidRepository masjidRepository, SettingsRepository settingsRepository,
                      AdminUserRepository adminUserRepository,
                      AdminMasjidMembershipRepository membershipRepository, PasswordEncoder passwordEncoder) {
        this.masjidRepository = masjidRepository;
        this.settingsRepository = settingsRepository;
        this.adminUserRepository = adminUserRepository;
        this.membershipRepository = membershipRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public Masjid createMasjid(String name) {
        String slug = "t" + UUID.randomUUID().toString().substring(0, 8);
        Masjid masjid = TenantContext.runAsRoot(() -> masjidRepository.save(
                Masjid.builder().slug(slug).name(name).build()));
        TenantContext.runAs(masjid.getId(), () -> {
            settingsRepository.save(MasjidSettings.builder().name(name).build());
        });
        return masjid;
    }

    public AdminUser createAdmin(Masjid masjid) {
        String email = "admin-" + UUID.randomUUID().toString().substring(0, 8) + "@example.com";
        AdminUser admin = adminUserRepository.save(AdminUser.builder()
                .email(email)
                .username(email)
                .fullName("Test Admin")
                .passwordHash(passwordEncoder.encode(PASSWORD))
                .build());
        membershipRepository.save(AdminMasjidMembership.builder()
                .adminUserId(admin.getId())
                .masjidId(masjid.getId())
                .build());
        return admin;
    }
}

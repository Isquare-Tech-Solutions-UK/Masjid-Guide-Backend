package com.masjidapp.roles;

import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.MasjidRole;
import com.masjidapp.exception.OwnerOnlyException;
import com.masjidapp.repository.AdminMasjidMembershipRepository;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Owner and admin roles at the current masjid (MG-223, B14). The API checks
 * them itself: hiding a button in the dashboard is not enough.
 */
@Component
@RequiredArgsConstructor
public class MasjidRoles {

    public static final String OWNER_ONLY = "Only an owner of this masjid can do this. Ask an owner, or contact support.";

    private final AdminMasjidMembershipRepository membershipRepository;
    /** The signed-in admin of the current request (request scoped). */
    private final AuthRequestContainer auth;

    /** The admin's role at the current masjid, or null when they aren't on it. */
    public MasjidRole roleOf(UUID adminUserId) {
        if (adminUserId == null) return null;
        return membershipRepository.findByAdminUserIdAndMasjidId(adminUserId, TenantContext.requireMasjidId())
                .map(m -> m.getRole())
                .orElse(null);
    }

    public boolean isOwner(AdminUser admin) {
        return admin != null && roleOf(admin.getId()) == MasjidRole.owner;
    }

    /** Throws 403 OWNER_ONLY unless the admin owns the current masjid. */
    public void requireOwner(AdminUser admin) {
        if (!isOwner(admin)) {
            throw new OwnerOnlyException(OWNER_ONLY);
        }
    }

    /** Throws 403 OWNER_ONLY unless the signed-in admin owns the current masjid. */
    public void requireOwner() {
        requireOwner(auth.getAdminUser());
    }

    /** Whether the signed-in admin owns the current masjid. */
    public boolean currentIsOwner() {
        return isOwner(auth.getAdminUser());
    }

    /** The role a new link to a masjid gets: owner when the masjid has none yet. */
    public MasjidRole firstOrAdmin(UUID masjidId) {
        return membershipRepository.existsByMasjidIdAndRole(masjidId, MasjidRole.owner) ? MasjidRole.admin : MasjidRole.owner;
    }
}

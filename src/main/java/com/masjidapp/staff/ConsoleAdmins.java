package com.masjidapp.staff;

import com.masjidapp.account.AccountRequests;
import com.masjidapp.account.AccountView;
import com.masjidapp.account.AdminInvites;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Masjid;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.MasjidRepository;
import com.masjidapp.tenant.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.UUID;

/**
 * A masjid's admins in MG Console (MG-229): our team invites, resends and
 * removes them the same way an owner does in My account (see {@link AdminInvites}).
 * Each call runs as the masjid, so its activity log gets the entries.
 */
@Service
@RequiredArgsConstructor
public class ConsoleAdmins {

    /** How the "you can now manage" email names who added them. */
    static final String TEAM = "The Masjid Guide team";

    private final AdminInvites invites;
    private final MasjidRepository masjidRepository;

    /** The admins, and after an invite who it was for. */
    public record AdminsView(List<AccountView.Admin> admins, AccountView.Invited invited) {
    }

    public AdminsView list(UUID masjidId) {
        masjid(masjidId);
        return TenantContext.runAs(masjidId, () -> new AdminsView(invites.admins(masjidId, null), null));
    }

    public AdminsView invite(UUID masjidId, AccountRequests.Invite body, AdminUser staff) {
        Masjid masjid = masjid(masjidId);
        return TenantContext.runAs(masjidId, () -> {
            AdminInvites.Invited done = invites.invite(masjid, body.fullName(), body.email(), body.role(), staff, TEAM);
            AdminUser a = done.admin();
            return new AdminsView(invites.admins(masjidId, null),
                    new AccountView.Invited(a.getId(), a.getFullName(), a.getEmail(), done.existingLogin()));
        });
    }

    public AdminsView resend(UUID masjidId, UUID adminId) {
        Masjid masjid = masjid(masjidId);
        return TenantContext.runAs(masjidId, () -> {
            invites.resend(masjid, adminId);
            return new AdminsView(invites.admins(masjidId, null), null);
        });
    }

    public AdminsView remove(UUID masjidId, UUID adminId, AdminUser staff) {
        masjid(masjidId);
        return TenantContext.runAs(masjidId, () -> {
            invites.remove(masjidId, adminId, staff);
            return new AdminsView(invites.admins(masjidId, null), null);
        });
    }

    private Masjid masjid(UUID masjidId) {
        return masjidRepository.findById(masjidId).orElseThrow(() -> new ResourceNotFoundException("Masjid not found"));
    }
}

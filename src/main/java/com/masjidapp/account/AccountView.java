package com.masjidapp.account;

import com.masjidapp.entity.MasjidRole;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** My account: the signed-in admin's details and everyone who can sign in to this masjid. */
public record AccountView(Me me, List<Admin> admins) {

    /**
     * @param pendingEmail a new email waiting for its confirmation link
     * @param role         owner or admin of this masjid
     */
    public record Me(UUID id, String fullName, String mobile, String email, String pendingEmail, MasjidRole role) {
    }

    /**
     * @param status active, invited (link sent, not used yet) or expired (link older than 7 days, not used)
     * @param you    the signed-in admin
     * @param role   owner or admin of this masjid
     */
    public record Admin(UUID id, String fullName, String email, LocalDateTime lastLoginAt, String status,
                        LocalDateTime invitedAt, boolean you, MasjidRole role) {
    }
}

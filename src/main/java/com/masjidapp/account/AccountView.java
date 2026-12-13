package com.masjidapp.account;

import com.masjidapp.entity.MasjidRole;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** My account: the signed-in admin's details and everyone who can sign in to this masjid. */
/**
 * @param invited after an invite only: who it was for, and whether they were
 *                added with the login they already had (MG-230)
 */
public record AccountView(Me me, List<Admin> admins, Invited invited) {

    /**
     * @param pendingEmail          a new email waiting for its confirmation link
     * @param pendingEmailExpiresAt  when that link stops working (a moment, with its zone)
     * @param role                   owner or admin of this masjid
     */
    public record Me(UUID id, String fullName, String mobile, String email, String pendingEmail,
                     java.time.Instant pendingEmailExpiresAt, MasjidRole role) {
    }

    /** existingLogin: they already had a Masjid Guide login, so they were added and can sign in now. */
    public record Invited(UUID id, String fullName, String email, boolean existingLogin) {
    }

    /** A masjid the signed-in admin can manage; current is the one this session is for. */
    public record MyMasjid(UUID id, String slug, String name, MasjidRole role, boolean current) {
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

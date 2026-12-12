package com.masjidapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Which masjids an admin may manage, and their role at each one.
 */
@Entity
@Table(name = "admin_masjid_memberships")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AdminMasjidMembership {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "admin_user_id", nullable = false)
    private UUID adminUserId;

    @Column(name = "masjid_id", nullable = false)
    private UUID masjidId;

    /** Owner or admin at this masjid; the API checks it (see MasjidRoles). */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    @Builder.Default
    private MasjidRole role = MasjidRole.admin;

    /** The admin who invited them from My account (null when our team set it up). */
    @Column(name = "invited_by")
    private UUID invitedBy;

    /** Notifications newer than this are unread for this admin at this masjid. */
    @Column(name = "notifications_read_at")
    private LocalDateTime notificationsReadAt;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}

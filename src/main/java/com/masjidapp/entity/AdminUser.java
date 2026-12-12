package com.masjidapp.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcType;
import org.hibernate.dialect.PostgreSQLEnumJdbcType;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "admin_users")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AdminUser {

    public static final String ONBOARDING_PENDING = "pending";
    public static final String ONBOARDING_DONE = "done";
    public static final String ONBOARDING_SKIPPED = "skipped";
    /** Welcome, then masjid details, prayer times, donations and Application, Pages & Screens. */
    public static final int ONBOARDING_LAST_STEP = 4;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 50)
    private String username;

    @Column(nullable = false, unique = true, length = 255)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash;

    @Column(name = "full_name", nullable = false, length = 100)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @JdbcType(PostgreSQLEnumJdbcType.class)
    @Column(columnDefinition = "admin_role")
    @Builder.Default
    private AdminRole role = AdminRole.admin;

    @Column(name = "is_active")
    @Builder.Default
    private boolean active = true;

    @Column(name = "failed_login_attempts")
    @Builder.Default
    private int failedLoginAttempts = 0;

    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    /** iSquare staff: may use the staff console (/staff/**) to onboard masjids. */
    @Column(name = "is_platform_staff", nullable = false)
    @Builder.Default
    private boolean platformStaff = false;

    @Column(name = "last_login_at")
    private LocalDateTime lastLoginAt;

    /** Optional; shown to the team when they need to reach the admin. */
    @Column(length = 30)
    private String mobile;

    /** A new email waiting for its confirmation link; sign-in uses {@link #email} until then. */
    @Column(name = "pending_email", length = 255)
    private String pendingEmail;

    @Column(name = "pending_email_token_hash", length = 64)
    private String pendingEmailTokenHash;

    @Column(name = "pending_email_expires_at")
    private LocalDateTime pendingEmailExpiresAt;

    /** Their role at the masjid, e.g. "Chair" (free text from the MG Console). */
    @Column(name = "role_title", length = 60)
    private String roleTitle;

    /** True while they still sign in with a temporary password from our team. */
    @Column(name = "must_change_password", nullable = false)
    @Builder.Default
    private boolean mustChangePassword = false;

    /** When the temporary password stops working. */
    @Column(name = "temp_password_expires_at")
    private LocalDateTime tempPasswordExpiresAt;

    /** When they last chose their own password. */
    @Column(name = "password_set_at")
    private LocalDateTime passwordSetAt;

    @Column(name = "first_login_at")
    private LocalDateTime firstLoginAt;

    /** Platform staff: their team, e.g. "Onboarding team". */
    @Column(name = "staff_team", length = 60)
    private String staffTeam;

    /**
     * The first-sign-in onboarding (MG Dashboard 13): "pending" until they
     * finish or skip it ("done" / "skipped"); null when it was never offered.
     */
    @Column(name = "onboarding_status", length = 10)
    private String onboardingStatus;

    /** The first onboarding step not yet finished: 0 welcome, 1–4 the checks. */
    @Column(name = "onboarding_step", nullable = false)
    @Builder.Default
    private int onboardingStep = 0;

    /** They chose "Do this later" on the donations step. */
    @Column(name = "onboarding_donations_later", nullable = false)
    @Builder.Default
    private boolean onboardingDonationsLater = false;

    /** They chose their own password: any temporary one is gone. */
    public void passwordChosen(LocalDateTime at) {
        mustChangePassword = false;
        tempPasswordExpiresAt = null;
        passwordSetAt = at;
    }

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at")
    private LocalDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
        updatedAt = LocalDateTime.now();
    }

    @PreUpdate
    protected void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    /**
     * Check if the account is currently locked
     */
    public boolean isLocked() {
        return lockedUntil != null && LocalDateTime.now().isBefore(lockedUntil);
    }

}

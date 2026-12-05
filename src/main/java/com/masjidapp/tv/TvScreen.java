package com.masjidapp.tv;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.TenantId;

import java.time.LocalDateTime;
import java.util.UUID;

/** A TV paired with the masjid. It names itself with the token it used while pairing. */
@Entity
@Table(name = "tv_screens")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TvScreen {

    /** A screen that hasn't checked in for this long shows as offline. */
    public static final java.time.Duration ONLINE_WINDOW = java.time.Duration.ofMinutes(10);

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @TenantId
    @Column(name = "masjid_id", nullable = false, updatable = false)
    private UUID masjidId;

    @Column(nullable = false, length = 60)
    private String name;

    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @Column(name = "paired_by")
    private UUID pairedBy;

    @Column(name = "paired_at", nullable = false)
    private LocalDateTime pairedAt;

    @Column(name = "last_seen_at")
    private LocalDateTime lastSeenAt;

    /** classic or big ({@link TvDisplayService#LAYOUTS}). */
    @Builder.Default
    @Column(nullable = false, length = 16)
    private String layout = TvDisplayService.DEFAULT_LAYOUT;
}

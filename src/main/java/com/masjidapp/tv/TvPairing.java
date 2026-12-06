package com.masjidapp.tv;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

/** A TV waiting to be paired, or paired, with a masjid. */
@Entity
@Table(name = "tv_pairings")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TvPairing {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(nullable = false, unique = true, length = 6)
    private String code;

    @Column(name = "poll_token_hash", nullable = false, unique = true, length = 64)
    private String pollTokenHash;

    @Column(name = "masjid_id")
    private UUID masjidId;

    @Column(name = "paired_by")
    private UUID pairedBy;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    @Column(name = "paired_at")
    private LocalDateTime pairedAt;

    @Column(name = "created_at", updatable = false)
    private LocalDateTime createdAt;

    public boolean isPaired() {
        return masjidId != null;
    }

    @PrePersist
    protected void onCreate() {
        createdAt = LocalDateTime.now();
    }
}

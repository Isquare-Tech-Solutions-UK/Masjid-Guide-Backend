package com.masjidapp.repository;

import com.masjidapp.entity.PasswordResetToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface PasswordResetTokenRepository extends JpaRepository<PasswordResetToken, UUID> {

    Optional<PasswordResetToken> findByTokenHash(String tokenHash);

    /** Retires every open link of an admin, so only the newest one works. */
    @Modifying
    @Query("UPDATE PasswordResetToken t SET t.usedAt = :now WHERE t.adminUserId = :adminUserId AND t.usedAt IS NULL")
    int retireOpenTokens(@Param("adminUserId") UUID adminUserId, @Param("now") LocalDateTime now);

    /** Retires the open links of one kind, so a reset link never cancels an invite (MG-228). */
    @Modifying
    @Query("UPDATE PasswordResetToken t SET t.usedAt = :now WHERE t.adminUserId = :adminUserId AND t.purpose = :purpose AND t.usedAt IS NULL")
    int retireOpenTokensOfPurpose(@Param("adminUserId") UUID adminUserId, @Param("purpose") String purpose,
                                  @Param("now") LocalDateTime now);

    /** Whether a newer link of the same kind was sent after this one. */
    boolean existsByAdminUserIdAndPurposeAndCreatedAtAfter(UUID adminUserId, String purpose, LocalDateTime after);

    /** The newest link of a kind for an admin (an invite's state comes from it). */
    Optional<PasswordResetToken> findFirstByAdminUserIdAndPurposeOrderByCreatedAtDesc(UUID adminUserId, String purpose);

    java.util.List<PasswordResetToken> findByAdminUserIdAndPurposeAndUsedAtAfter(UUID adminUserId, String purpose, java.time.LocalDateTime after);
}

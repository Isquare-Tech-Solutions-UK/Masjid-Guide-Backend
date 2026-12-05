package com.masjidapp.tv;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TvPairingRepository extends JpaRepository<TvPairing, UUID> {

    Optional<TvPairing> findByCode(String code);

    Optional<TvPairing> findByPollTokenHash(String pollTokenHash);

    /** Frees codes nobody claimed, and paired rows the TV has had time to read. */
    @Modifying
    @Query("DELETE FROM TvPairing p WHERE p.expiresAt < :before")
    int deleteExpiredBefore(@Param("before") LocalDateTime before);
}

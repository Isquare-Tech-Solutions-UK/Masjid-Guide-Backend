package com.masjidapp.repository;

import com.masjidapp.entity.Donation;
import com.masjidapp.entity.DonationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public interface DonationRepository extends JpaRepository<Donation, UUID> {

    Page<Donation> findByCampaignId(UUID uuid, Pageable pageable);
    Page<Donation> findByCampaignIdAndStatus(UUID uuid, DonationStatus status, Pageable pageable);

    @Modifying
    @Query("""
        UPDATE Donation d
        SET d.status = 'completed',
            d.completedAt = CURRENT_TIMESTAMP,
            d.updatedAt = CURRENT_TIMESTAMP
        WHERE d.id = :id AND d.status != 'completed'
    """)
    int markCompletedIfNotAlready(@Param("id") UUID id);

    // JPQL, not native SQL, so Hibernate adds the current masjid to every query.

    @Query("SELECT COALESCE(SUM(d.amount), 0) FROM Donation d WHERE d.campaign.id = :campaignId AND d.status = com.masjidapp.entity.DonationStatus.completed")
    BigDecimal sumCompletedAmountsByCampaignId(@Param("campaignId") UUID campaignId);

    @Query("SELECT COUNT(d) FROM Donation d WHERE d.campaign.id = :campaignId AND d.status = com.masjidapp.entity.DonationStatus.completed")
    long countCompletedByCampaignId(@Param("campaignId") UUID campaignId);

    @Query("SELECT COALESCE(SUM(d.amount), 0) FROM Donation d WHERE d.status = com.masjidapp.entity.DonationStatus.completed")
    BigDecimal sumAllCompleted();

    @Query("SELECT COUNT(d) FROM Donation d WHERE d.status = com.masjidapp.entity.DonationStatus.completed")
    long countAllCompleted();

    /** Completed donations with {@code from <= completedAt < to}. */
    @Query("SELECT COALESCE(SUM(d.amount), 0) FROM Donation d WHERE d.status = com.masjidapp.entity.DonationStatus.completed AND d.completedAt >= :from AND d.completedAt < :to")
    BigDecimal sumCompletedBetween(@Param("from") Instant from, @Param("to") Instant to);

}

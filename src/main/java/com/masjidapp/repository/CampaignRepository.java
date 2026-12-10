package com.masjidapp.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Collection;
import org.springframework.data.repository.query.Param;
import com.masjidapp.entity.Campaign;
import com.masjidapp.entity.CampaignStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.UUID;

public interface CampaignRepository extends JpaRepository<Campaign, UUID> {

    Page<Campaign> findByOrderByStartDateDescEndDateAsc(Pageable pageable);
    Page<Campaign> findByStatusInOrderByStartDateDescEndDateAsc(
            Pageable pageable, Iterable<CampaignStatus> statuses);

    @Modifying
    @Query("""
        UPDATE Campaign c
        SET c.raisedAmount = COALESCE(c.raisedAmount, 0) + :amount,
            c.donorCount = COALESCE(c.donorCount, 0) + 1,
            c.updatedAt = CURRENT_TIMESTAMP
        WHERE c.id = :campaignId
    """)
    void incrementCampaign(UUID campaignId, BigDecimal amount);

    long countByStatus(CampaignStatus status);

    /** Live campaigns whose end date is before {@code today} become completed. */
    @Modifying
    @Query("""
        UPDATE Campaign c
        SET c.status = :completed,
            c.endedAt = CURRENT_TIMESTAMP,
            c.updatedAt = CURRENT_TIMESTAMP
        WHERE c.status IN :live AND c.endDate < :today
    """)
    int completeEndedBefore(@Param("live") Collection<CampaignStatus> live, @Param("today") LocalDate today,
                             @Param("completed") CampaignStatus completed);


    // Compared as text: an enum literal in JPQL is cast to a Postgres type named after the Java class, which doesn't exist.
    String STATUS_ORDER = "CASE CAST(c.status AS String) WHEN 'active' THEN 0 WHEN 'paused' THEN 0 WHEN 'draft' THEN 1 ELSE 2 END";

    /** Admin list: live first, then drafts, then finished; newest start first. {@code pattern} is a lower-case LIKE pattern. */
    @Query("SELECT c FROM Campaign c WHERE c.status IN :statuses AND (LOWER(c.title) LIKE :pattern OR LOWER(c.category) LIKE :pattern) "
            + "ORDER BY " + STATUS_ORDER + ", c.startDate DESC")
    Page<Campaign> searchAdmin(@Param("statuses") Collection<CampaignStatus> statuses, @Param("pattern") String pattern, Pageable pageable);

    @Query("SELECT c.status, COUNT(c) FROM Campaign c WHERE LOWER(c.title) LIKE :pattern OR LOWER(c.category) LIKE :pattern GROUP BY c.status")
    List<Object[]> countByStatusMatching(@Param("pattern") String pattern);

    @Query("SELECT COUNT(c) FROM Campaign c WHERE c.status IN :statuses AND c.endDate >= :from AND c.endDate < :to")
    long countEndingBetween(@Param("statuses") Collection<CampaignStatus> statuses, @Param("from") LocalDate from, @Param("to") LocalDate to);

    Page<Campaign> findByStatusInAndShowOnAppTrueOrderByStartDateDescEndDateAsc(Collection<CampaignStatus> statuses, Pageable pageable);
    Page<Campaign> findByStatusInAndShowOnWebsiteTrueOrderByStartDateDescEndDateAsc(Collection<CampaignStatus> statuses, Pageable pageable);
    Page<Campaign> findByStatusInAndShowOnTvTrueOrderByStartDateDescEndDateAsc(Collection<CampaignStatus> statuses, Pageable pageable);
}

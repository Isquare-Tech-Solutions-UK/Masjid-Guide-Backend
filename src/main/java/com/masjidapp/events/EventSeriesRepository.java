package com.masjidapp.events;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public interface EventSeriesRepository extends JpaRepository<EventSeries, UUID> {

    /** Series that still need occurrences made before the horizon. */
    @Query("SELECT s FROM EventSeries s WHERE s.generatedUntil < :horizon"
            + " AND (s.untilDate IS NULL OR s.generatedUntil < s.untilDate)")
    List<EventSeries> findNeedingOccurrences(@Param("horizon") LocalDate horizon);
}

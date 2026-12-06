package com.masjidapp.repository;

import com.masjidapp.entity.Event;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface EventRepository extends JpaRepository<Event, UUID> {
    List<Event> findByNotificationSentTrueOrderByNotificationSentAtDesc();

    /** Published events starting in a window that have not had their reminder. */
    List<Event> findByStatusAndReminderSentAtIsNullAndDateAfterAndDateLessThanEqual(
            com.masjidapp.entity.EventStatus status, LocalDateTime after, LocalDateTime until);

    /** The latest occurrence of a series: the template for the next ones. */
    Optional<Event> findFirstBySeriesIdOrderByDateDesc(UUID seriesId);

    /** Occurrences of a series after a moment, earliest first. */
    List<Event> findBySeriesIdAndDateAfterOrderByDateAsc(UUID seriesId, LocalDateTime after);

    /** Whether any event still shows this image; occurrences of a series share theirs. */
    @Query(value = "SELECT count(*) > 0 FROM events WHERE is_deleted = false"
            + " AND images @> jsonb_build_array(CAST(:url AS text))", nativeQuery = true)
    boolean isImageInUse(@Param("url") String url);
}




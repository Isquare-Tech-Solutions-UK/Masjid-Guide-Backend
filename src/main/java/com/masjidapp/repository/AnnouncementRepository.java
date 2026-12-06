package com.masjidapp.repository;

import com.masjidapp.entity.Announcement;
import com.masjidapp.entity.AnnouncementStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Repository
public interface AnnouncementRepository extends JpaRepository<Announcement, UUID> {
    List<Announcement> findByNotificationSentTrueOrderByNotificationSentAtDesc();

    /** Scheduled announcements whose time has come (current masjid only). */
    List<Announcement> findByStatusAndScheduledAtLessThanEqual(AnnouncementStatus status, LocalDateTime now);
}


package com.masjidapp.adminnotifications;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface AdminNotificationRepository extends JpaRepository<AdminNotification, UUID> {

    List<AdminNotification> findTop100ByCreatedAtAfterOrderByCreatedAtDesc(LocalDateTime after);

    boolean existsByKindAndRefIdAndTitle(String kind, UUID refId, String title);

    @Modifying
    @Query("DELETE FROM AdminNotification n WHERE n.createdAt < :before")
    int deleteOlderThan(@Param("before") LocalDateTime before);
}

package com.masjidapp.service;

import com.masjidapp.dto.request.CreateAnnouncementRequest;
import com.masjidapp.dto.request.UpdateAnnouncementRequest;
import com.masjidapp.dto.response.AnnouncementResponse;
import com.masjidapp.entity.AdminUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.LocalDateTime;
import java.util.UUID;

public interface AnnouncementService {

    AnnouncementResponse createAnnouncement(CreateAnnouncementRequest request, AdminUser createdBy);

    AnnouncementResponse updateAnnouncement(UUID announcementId, UpdateAnnouncementRequest request, AdminUser updatedBy, String ipAddress, String userAgent);

    Page<AnnouncementResponse> getAdminAnnouncements(String status, LocalDateTime startDate, LocalDateTime endDate, String search, Pageable pageable);

    Page<AnnouncementResponse> getMemberAnnouncements(LocalDateTime startDate, LocalDateTime endDate,
                                                     com.masjidapp.entity.Channel channel, Pageable pageable);

    AnnouncementResponse getAnnouncementById(UUID announcementId);

    void deleteAnnouncement(UUID announcementId, AdminUser deletedBy);

    AnnouncementResponse changeAnnouncementStatus(UUID announcementId, String statusRaw, AdminUser updatedBy, String ipAddress, String userAgent);

    /**
     * Send a push notification for a sent announcement to all registered devices.
     * - Can only notify announcements with status = sent.
     * - Sets notification_sent = true and records notification_sent_at.
     * - Returns the number of devices successfully notified (1 for topic sends).
     */
    int notifyAnnouncement(UUID announcementId);

    AnnouncementResponse getAdminAnnouncementById(UUID announcementId);

    /** Counts for the admin filter tabs: all, draft, scheduled, sent. */
    java.util.Map<String, Long> countAdminAnnouncements(String search);

    /** Show or hide it on the website and TV; the app is not affected. Null keeps a flag. */
    AnnouncementResponse setWebsiteAndTv(UUID announcementId, Boolean showOnWebsite, Boolean showOnTv);

    /**
     * Sends every scheduled announcement of the current masjid that is due at
     * {@code now} (the masjid's local wall-clock time): marks it sent and pushes it.
     *
     * @return how many were sent
     */
    int sendDueScheduledAnnouncements(LocalDateTime now);
}

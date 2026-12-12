package com.masjidapp.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.masjidapp.entity.Announcement;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class AnnouncementResponse {
    private UUID id;
    private String title;
    private String message;
    private String status;
    @com.masjidapp.util.WallClock
    private LocalDateTime scheduledAt;
    private Boolean notificationSent;
    private LocalDateTime notificationSentAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private Boolean showOnApp;
    private Boolean showOnWebsite;
    private Boolean showOnTv;
    private Boolean important;
    /** Admin only: how many app installs opened it. */
    private Long readCount;
    private String link;
    private LocalDateTime sentAt;
    /** Admin only: phones with the app when the push went out. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private Integer recipientCount;
    /** Admin only. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String createdByName;
    /** Admin only. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String sentByName;

    public static AnnouncementResponse fromEntity(Announcement announcement) {
        if (announcement == null) return null;

        return AnnouncementResponse.builder()
                .id(announcement.getId())
                .title(announcement.getTitle())
                .message(announcement.getMessage())
                .status(announcement.getStatus() != null ? announcement.getStatus().name() : null)
                .scheduledAt(announcement.getScheduledAt())
                .notificationSent(announcement.getNotificationSent())
                .notificationSentAt(announcement.getNotificationSentAt())
                .createdAt(announcement.getCreatedAt())
                .updatedAt(announcement.getUpdatedAt())
                .showOnApp(announcement.getChannels().isApp())
                .showOnWebsite(announcement.getChannels().isWebsite())
                .showOnTv(announcement.getChannels().isTv())
                .important(announcement.isImportant())
                .link(announcement.getLink())
                .sentAt(announcement.getSentAt())
                .build();
    }

    /** With the admin-only fields: who created and sent it, and how many phones it went to. */
    public static AnnouncementResponse forAdmin(Announcement announcement) {
        AnnouncementResponse response = fromEntity(announcement);
        if (response == null) return null;
        response.setCreatedByName(announcement.getCreatedBy() != null ? announcement.getCreatedBy().getFullName() : null);
        response.setSentByName(announcement.getSentByName());
        response.setRecipientCount(announcement.getRecipientCount());
        return response;
    }
}

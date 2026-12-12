package com.masjidapp.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.masjidapp.entity.Event;
import com.masjidapp.entity.EventStatus;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EventResponse {

    @JsonProperty("id")
    private UUID id;

    @JsonProperty("title")
    private String title;

    @JsonProperty("speaker")
    private String speaker;

    @JsonProperty("date")
    @com.masjidapp.util.WallClock
    private LocalDateTime date;

    /** Null for events without an end time. */
    @JsonProperty("endDate")
    @com.masjidapp.util.WallClock
    private LocalDateTime endDate;

    @JsonProperty("link")
    private String link;

    @JsonProperty("images")
    private List<String> images;

    @JsonProperty("description")
    private String description;

    @JsonProperty("venue")
    private String venue;

    @JsonProperty("status")
    private EventStatus status;

    @JsonProperty("notificationSent")
    private boolean notificationSent;

    @JsonProperty("notificationSentAt")
    private LocalDateTime notificationSentAt;

    @JsonProperty("createdBy")
    private UUID createdBy;

    @JsonProperty("publishedAt")
    private LocalDateTime publishedAt;

    @JsonProperty("createdAt")
    private LocalDateTime createdAt;

    @JsonProperty("updatedAt")
    private LocalDateTime updatedAt;

    private Boolean showOnApp;

    private Boolean showOnWebsite;

    private Boolean showOnTv;

    /** When it was cancelled; null unless status is cancelled. */
    private LocalDateTime cancelledAt;

    private String cancelReason;

    /** How the event repeats; null for a one-off event. */
    private com.masjidapp.events.RepeatResponse repeat;

    /** The event's type, e.g. "Talk"; null when none was picked. */
    private String type;

    /** Admin views only: who created it. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String createdByName;

    /** Admin views only: who cancelled it. */
    @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
    private String cancelledByName;

    /**
     * Convert Event entity to EventResponse DTO.
     */
    public static EventResponse fromEntity(Event event) {
        return EventResponse.builder()
                .id(event.getId())
                .title(event.getTitle())
                .speaker(event.getSpeaker())
                .date(event.getDate())
                .endDate(event.getEndDate())
                .link(event.getLink())
                .images(event.getImages())
                .description(event.getDescription())
                .venue(event.getVenue())
                .status(event.getStatus())
                .notificationSent(event.isNotificationSent())
                .notificationSentAt(event.getNotificationSentAt())
                .createdBy(event.getCreatedBy() != null ? event.getCreatedBy().getId() : null)
                .publishedAt(event.getPublishedAt())
                .createdAt(event.getCreatedAt())
                .updatedAt(event.getUpdatedAt())
                .showOnApp(event.getChannels() == null || event.getChannels().isApp())
                .showOnWebsite(event.getChannels() == null || event.getChannels().isWebsite())
                .showOnTv(event.getChannels() == null || event.getChannels().isTv())
                .cancelledAt(event.getCancelledAt())
                .cancelReason(event.getCancelReason())
                .repeat(com.masjidapp.events.RepeatResponse.of(event.getSeries()))
                .type(event.getEventType())
                .build();
    }

    /** As {@link #fromEntity}, plus the admin names members never see. */
    public static EventResponse forAdmin(Event event) {
        EventResponse response = fromEntity(event);
        response.setCreatedByName(event.getCreatedBy() != null ? event.getCreatedBy().getFullName() : null);
        response.setCancelledByName(event.getCancelledByName());
        return response;
    }
}



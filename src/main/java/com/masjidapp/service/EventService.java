package com.masjidapp.service;

import com.masjidapp.dto.request.CreateEventRequest;
import com.masjidapp.dto.request.UpdateEventRequest;
import com.masjidapp.dto.response.EventResponse;
import com.masjidapp.entity.AdminUser;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface EventService {

    /**
     * Create a new event with optional image uploads.
     */
    EventResponse createEvent(CreateEventRequest request, List<MultipartFile> images, AdminUser createdBy);

    /**
     * Update an existing event by ID.
     * - Supports partial updates (only non-null fields are changed).
     * - Handles optional image replacement.
     * - Enforces business rules on status transitions.
     */
    EventResponse updateEvent(
            UUID eventId,
            UpdateEventRequest request,
            List<MultipartFile> newImages,
            AdminUser updatedBy,
            String ipAddress,
            String userAgent);

    /**
     * Delete a draft event.
     */
    default void deleteEvent(UUID eventId, AdminUser deletedBy) {
        deleteEvent(eventId, deletedBy, false);
    }

    /** Soft-deletes an event; with {@code andFollowing}, also every later occurrence of its series, and ends the series. */
    void deleteEvent(UUID eventId, AdminUser deletedBy, boolean andFollowing);

    /**
     * Change the status of an event.
     */
    EventResponse changeEventStatus(UUID eventId, String status, AdminUser updatedBy, String ipAddress, String userAgent);

    /**
     * Get all paginated events with filters.
     * - Returns all events (no admin filtering).
     * - Supports status, upcoming/past, and date range filters.
     */
    default Page<EventResponse> getAdminEvents(
            String status,
            Boolean upcoming,
            Boolean past,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String search,
            Pageable pageable) {
        return getAdminEvents(status, upcoming, past, startDate, endDate, search, false, pageable);
    }

    /** As above; with {@code collapseSeries} a repeating event is listed once, by its next matching occurrence. */
    Page<EventResponse> getAdminEvents(
            String status,
            Boolean upcoming,
            Boolean past,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String search,
            boolean collapseSeries,
            Pageable pageable);

    /**
     * Get a single event by ID.
     * - Only returns the event if it was created by the given admin.
     * - Throws ResourceNotFoundException if event not found or doesn't belong to admin.
     */
    EventResponse getEventById(UUID eventId);

    /** As {@link #getEventById}, with the admin names (created by, cancelled by). */
    EventResponse getAdminEventById(UUID eventId);

    /** How many events the admin list has for each status (published ones that ended count as completed), and in all. */
    default java.util.Map<String, Long> countAdminEvents(String search) {
        return countAdminEvents(search, false);
    }

    /** As above; with {@code collapseSeries} a repeating event counts once in "all" and once in each status its occurrences hold. */
    java.util.Map<String, Long> countAdminEvents(String search, boolean collapseSeries);

    /**
     * Get published events for members (API key protected).
     * - Only returns events with status = published.
     * - Supports upcoming/past and date range filters.
     */
    default Page<EventResponse> getMemberEvents(
            Boolean upcoming,
            Boolean past,
            LocalDateTime startDate,
            LocalDateTime endDate,
            com.masjidapp.entity.Channel channel,
            Pageable pageable) {
        return getMemberEvents(upcoming, past, startDate, endDate, channel, false, pageable);
    }

    /**
     * Published events for members. With {@code includeCancelled}, also events
     * that were published and then cancelled. Upcoming events come soonest first,
     * past events latest first.
     */
    default Page<EventResponse> getMemberEvents(
            Boolean upcoming,
            Boolean past,
            LocalDateTime startDate,
            LocalDateTime endDate,
            com.masjidapp.entity.Channel channel,
            boolean includeCancelled,
            Pageable pageable) {
        return getMemberEvents(upcoming, past, startDate, endDate, channel, includeCancelled, false, pageable);
    }

    /**
     * As above. With {@code collapseSeries}, a repeating event is listed once instead of once
     * per occurrence: by its next occurrence that is still to come, or its last one when all
     * have passed. One-off events are listed as usual.
     */
    Page<EventResponse> getMemberEvents(
            Boolean upcoming,
            Boolean past,
            LocalDateTime startDate,
            LocalDateTime endDate,
            com.masjidapp.entity.Channel channel,
            boolean includeCancelled,
            boolean collapseSeries,
            Pageable pageable);

    /**
     * Cancels an event and, unless {@code notify} is false, tells members with
     * one push. With {@code andFollowing}, also every later occurrence of its
     * series, which then ends. Returns the cancelled event.
     */
    EventResponse cancelEvent(UUID eventId, String reason, boolean notify, boolean andFollowing,
                              AdminUser cancelledBy, String ipAddress, String userAgent);

    /**
     * Send a push notification for a published event to all registered devices.
     * - Can only notify published events.
     * - Sets notification_sent = true and records notification_sent_at.
     * - Returns the number of devices successfully notified.
     */
    int notifyEvent(UUID eventId);
}



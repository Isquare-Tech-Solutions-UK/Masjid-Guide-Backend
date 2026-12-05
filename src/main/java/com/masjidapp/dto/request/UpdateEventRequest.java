package com.masjidapp.dto.request;

import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO for updating an existing event.
 * All fields are optional; only non-null values will be updated.
 * Bound from multipart/form-data using @ModelAttribute.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UpdateEventRequest {

    @Size(max = 255, message = "Title must not exceed 255 characters")
    private String title;

    @Size(max = 255, message = "Speaker must not exceed 255 characters")
    private String speaker;

    /**
     * Event date as ISO-8601 datetime string, e.g. 2025-02-15T18:00:00.
     * Will be parsed into LocalDateTime.
     */
    private String date;

    /**
     * Event end as ISO-8601 datetime string, e.g. 2025-02-15T20:00:00.
     * Unlike other fields, null leaves it unchanged and an empty string clears it.
     */
    private String endDate;

    @Size(max = 500, message = "Link must not exceed 500 characters")
    private String link;

    @Size(max = 5000, message = "Description must be at most 5000 characters")
    private String description;

    @Size(max = 255, message = "Venue must not exceed 255 characters")
    private String venue;

    /**
     * Optional status change.
     * Allowed: draft, published, cancelled, completed.
     */
    private String status;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show in the app (default true)")
    private Boolean showOnApp;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show on the masjid website (default true)")
    private Boolean showOnWebsite;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show on the masjid TV (default true)")
    private Boolean showOnTv;

    /** For an occurrence of a repeating event: true applies the change to it and every later occurrence. */
    private boolean applyToFollowing;

    /** One of the masjid's event types; null leaves it, empty clears it. */
    @jakarta.validation.constraints.Size(max = 20, message = "Type must be at most 20 characters")
    private String type;

    /** A published event shown in the app: tell everyone with a push that it changed. */
    private boolean notifyMembers;
}

package com.masjidapp.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Request DTO for creating a new event.
 * Bound from multipart/form-data using @ModelAttribute.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateEventRequest {

    /**
     * Checks only for publishing (MG-218, B12): a draft needs just a title and a date, so
     * an admin can save one half-written; speaker, description and venue are needed to publish.
     */
    public interface Publish {
    }

    @NotBlank(message = "Title is required")
    @Size(max = 255, message = "Title must not exceed 255 characters")
    private String title;

    @NotBlank(message = "Speaker is required", groups = Publish.class)
    @Size(max = 255, message = "Speaker must not exceed 255 characters")
    private String speaker;

    /**
     * Event date as ISO-8601 datetime string, e.g. 2025-02-15T18:00:00.
     * Will be parsed into LocalDateTime.
     */
    @NotBlank(message = "Date is required")
    private String date;

    /**
     * Optional event end as ISO-8601 datetime string, e.g. 2025-02-15T20:00:00.
     * Must be after {@code date} when provided.
     */
    private String endDate;

    @Size(max = 500, message = "Link must not exceed 500 characters")
    private String link;

    @NotBlank(message = "Description is required", groups = Publish.class)
    @Size(max = 5000, message = "Description must be at most 5000 characters")
    private String description;

    @NotBlank(message = "Venue is required", groups = Publish.class)
    @Size(max = 255, message = "Venue must not exceed 255 characters")
    private String venue;

    /**
     * Optional status, defaults to draft if not provided.
     * Allowed: draft, published.
     */
    private String status;

    /** Whether this request publishes the event (status "published"); otherwise it's a draft. */
    public boolean publishes() {
        return status != null && "published".equalsIgnoreCase(status.trim());
    }

    /** The publish-only checks, for a saved draft about to be published. */
    public static CreateEventRequest forPublishCheck(String speaker, String description, String venue) {
        return CreateEventRequest.builder().speaker(speaker).description(description).venue(venue).build();
    }

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show in the app (default true)")
    private Boolean showOnApp;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show on the masjid website (default true)")
    private Boolean showOnWebsite;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show on the masjid TV (default true)")
    private Boolean showOnTv;

    @io.swagger.v3.oas.annotations.media.Schema(description = "One of the masjid's event types, at most 20 characters")
    @jakarta.validation.constraints.Size(max = 20, message = "Type must be at most 20 characters")
    private String type;

    @io.swagger.v3.oas.annotations.media.Schema(description = "none (default), daily, weekly or monthly")
    private String repeat;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Every N days, weeks or months (default 1)")
    private Integer repeatInterval;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Weekly: MON,FRI (default the event's weekday)")
    private String repeatDays;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Monthly: date (the 15th, default) or weekday (the first Friday)")
    private String repeatMonthlyBy;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Last day, yyyy-MM-dd. Leave empty with repeatCount for no end")
    private String repeatUntil;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Number of occurrences, including the first")
    private Integer repeatCount;

    public com.masjidapp.events.RepeatRequest repeatRequest() {
        return new com.masjidapp.events.RepeatRequest(repeat, repeatInterval, repeatDays, repeatMonthlyBy,
                repeatUntil, repeatCount);
    }
}

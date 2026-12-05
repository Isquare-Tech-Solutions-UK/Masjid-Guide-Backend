package com.masjidapp.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Request object for creating a new announcement")
public class CreateAnnouncementRequest {

    @Schema(description = "Title of the announcement", example = "Masjid Maintenance Work Tomorrow")
    @NotBlank(message = "Title is required")
    @Size(min = 2, max = 60, message = "Title must be between 2 and 60 characters")
    private String title;

    @Schema(description = "Message/Details of the announcement", example = "Please note that the masjid will undergo light maintenance tomorrow...")
    @NotBlank(message = "Message is required")
    @Size(max = 500, message = "Message must be at most 500 characters")
    private String message;

    @Schema(description = "Scheduled date and time (ISO-8601)", example = "2025-10-17T09:00:00")
    private String scheduledAt;

    @Schema(description = "Status of the announcement (draft, scheduled, sent)", example = "draft")
    private String status;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show in the app (default true)")
    private Boolean showOnApp;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show on the masjid website (default true)")
    private Boolean showOnWebsite;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Show on the masjid TV (default true)")
    private Boolean showOnTv;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Important: shown first and highlighted (default false)")
    private Boolean important;

    @io.swagger.v3.oas.annotations.media.Schema(description = "Optional link shown with the announcement, http(s), at most 500 characters")
    private String link;
}

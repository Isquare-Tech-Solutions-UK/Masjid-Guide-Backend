package com.masjidapp.controller.admin;

import com.masjidapp.dto.container.AuthRequestContainer;
import com.masjidapp.dto.request.CreateEventRequest;
import com.masjidapp.dto.request.UpdateEventRequest;
import com.masjidapp.dto.response.ApiResponse;
import com.masjidapp.dto.response.EventResponse;
import com.masjidapp.service.EventService;
import jakarta.servlet.http.HttpServletRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/admin/events")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "Admin Events", description = "Endpoints for managing masjid events — create, list, and view event details")
@io.swagger.v3.oas.annotations.security.SecurityRequirement(name = "bearerAuth")
public class AdminEventController {

        private final EventService eventService;
        private final AuthRequestContainer authRequestContainer;
        private final Validator validator;

        /**
         * The event DTOs are built by hand from multipart params, so Spring never
         * runs their constraints. Validate explicitly; violations become a 400.
         */
        private <T> void validate(T request, Class<?>... groups) {
                java.util.Set<ConstraintViolation<T>> violations = validator.validate(request, groups);
                if (!violations.isEmpty()) {
                        throw new ConstraintViolationException(violations);
                }
        }

        /**
         * POST /admin/events
         * Create a new event with optional image uploads.
         */
        @Operation(summary = "Create Event", description = "Create a new event with optional image uploads. Accepts multipart/form-data.")
        @ApiResponses(value = {
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "201", description = "Event created successfully"),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Validation error", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
        })
        @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
        public ResponseEntity<ApiResponse<EventResponse>> createEvent(
                        @Parameter(description = "Event Title") @RequestParam("title") String title,
                        @Parameter(description = "Speaker Name") @RequestParam(value = "speaker", required = false) String speaker,
                        @Parameter(description = "Event Date (ISO-8601, e.g. 2025-02-15T18:00:00)") @RequestParam("date") String date,
                        @Parameter(description = "Event End (ISO-8601, e.g. 2025-02-15T20:00:00), must be after date") @RequestParam(value = "endDate", required = false) String endDate,
                        @Parameter(description = "Event/Registration Link") @RequestParam(value = "link", required = false) String link,
                        @Parameter(description = "Event Description") @RequestParam(value = "description", required = false) String description,
                        @Parameter(description = "Event Venue") @RequestParam(value = "venue", required = false) String venue,
                        @Parameter(description = "Status (draft, published)", example = "draft") @RequestParam(value = "status", required = false, defaultValue = "draft") String status,
                        @Parameter(description = "Show in the app (default true)") @RequestParam(value = "showOnApp", required = false) Boolean showOnApp,
                        @Parameter(description = "Show on the masjid website (default true)") @RequestParam(value = "showOnWebsite", required = false) Boolean showOnWebsite,
                        @Parameter(description = "Show on the masjid TV (default true)") @RequestParam(value = "showOnTv", required = false) Boolean showOnTv,
                        @Parameter(description = "Event type, e.g. Talk; a new one is added to the masjid's event types") @RequestParam(value = "type", required = false) String type,
                        @Parameter(description = "Repeat: none (default), daily, weekly or monthly") @RequestParam(value = "repeat", required = false) String repeat,
                        @Parameter(description = "Every N days, weeks or months (default 1, at most 12)") @RequestParam(value = "repeatInterval", required = false) Integer repeatInterval,
                        @Parameter(description = "Weekly: days, e.g. MON,FRI (default the event's weekday, which must be included)") @RequestParam(value = "repeatDays", required = false) String repeatDays,
                        @Parameter(description = "Monthly: date (the 15th, default) or weekday (the first Friday; the 5th means last)") @RequestParam(value = "repeatMonthlyBy", required = false) String repeatMonthlyBy,
                        @Parameter(description = "Last day of the repeat, yyyy-MM-dd, at most two years ahead") @RequestParam(value = "repeatUntil", required = false) String repeatUntil,
                        @Parameter(description = "Number of occurrences including the first, 2 to 200. With neither this nor repeatUntil it repeats until deleted") @RequestParam(value = "repeatCount", required = false) Integer repeatCount,
                        @Parameter(description = "Event Images") @RequestPart(value = "images", required = false) List<MultipartFile> images) {

                log.info("Received request to create event. title={}, speaker={}, date={}",
                                title, speaker, date);

                CreateEventRequest request = CreateEventRequest.builder()
                                .title(title)
                                .speaker(speaker)
                                .date(date)
                                .endDate(endDate)
                                .link(link)
                                .description(description)
                                .venue(venue)
                                .status(status)
                                .showOnApp(showOnApp)
                                .showOnWebsite(showOnWebsite)
                                .showOnTv(showOnTv)
                                .type(type)
                                .repeat(repeat)
                                .repeatInterval(repeatInterval)
                                .repeatDays(repeatDays)
                                .repeatMonthlyBy(repeatMonthlyBy)
                                .repeatUntil(repeatUntil)
                                .repeatCount(repeatCount)
                                .build();
                validate(request, request.publishes()
                                ? new Class<?>[]{jakarta.validation.groups.Default.class, CreateEventRequest.Publish.class}
                                : new Class<?>[]{jakarta.validation.groups.Default.class});

                EventResponse eventResponse = eventService.createEvent(request, images,
                                authRequestContainer.getAdminUser());

                return ResponseEntity.status(HttpStatus.CREATED)
                                .body(ApiResponse.success(eventResponse));
        }

        @Operation(summary = "Count Events (Admin)", description = "How many events each status filter holds, for the list's filter tabs. A published event that has ended counts as completed.")
        @GetMapping("/counts")
        public ResponseEntity<ApiResponse<Map<String, Long>>> countEvents(
                        @Parameter(description = "Same search as the list") @RequestParam(required = false) String search,
                        @Parameter(description = "Count a repeating event once in each status its occurrences hold, as the list does with collapseSeries") @RequestParam(defaultValue = "false") boolean collapseSeries) {
                return ResponseEntity.ok(ApiResponse.success(eventService.countAdminEvents(search, collapseSeries)));
        }

        /**
         * GET /admin/events
         * Returns all events (including drafts) for admin with filters and pagination.
         */
        @Operation(summary = "List Events (Admin)", description = "Returns all events (including drafts) for admin with optional filters and pagination. Sorted by event date descending.")
        @ApiResponses(value = {
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Events retrieved successfully"),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
        })
        @GetMapping
        public ResponseEntity<ApiResponse<Map<String, Object>>> getEventsForAdmin(
                        @Parameter(description = "Filter by status (draft, published, cancelled, completed)") @RequestParam(required = false) String status,
                        @Parameter(description = "Future events only") @RequestParam(required = false) Boolean upcoming,
                        @Parameter(description = "Past events only") @RequestParam(required = false) Boolean past,
                        @Parameter(description = "Start date range (ISO-8601)") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
                        @Parameter(description = "End date range (ISO-8601)") @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate,
                        @Parameter(description = "Search title or description") @RequestParam(required = false) String search,
                        @Parameter(description = "List a repeating event once, by its next occurrence that matches the filters") @RequestParam(defaultValue = "false") boolean collapseSeries,
                        @Parameter(description = "Page number (0-indexed)", example = "0") @RequestParam(defaultValue = "0") int page,
                        @Parameter(description = "Page size", example = "20") @RequestParam(defaultValue = "20") int size) {

                log.info("Fetching all events - status={}, upcoming={}, past={}, startDate={}, endDate={}, search={}, page={}, size={}",
                                status, upcoming, past, startDate, endDate, search, page, size);

                Pageable pageable = PageRequest.of(page, size, Sort.by("date").descending());
                Page<EventResponse> pageResult = eventService.getAdminEvents(
                                status, upcoming, past, startDate, endDate, search, collapseSeries, pageable);

                Map<String, Object> data = new HashMap<>();
                data.put("content", pageResult.getContent());
                data.put("pagination", buildPagination(pageResult));

                return ResponseEntity.ok(ApiResponse.success(data));
        }

        /**
         * GET /admin/events/{id}
         * Get a single event by ID.
         * Only returns events created by the authenticated admin.
         */
        @Operation(summary = "Get Event by ID", description = "Retrieve a single event by its UUID.")
        @ApiResponses(value = {
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Event retrieved successfully"),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Event not found", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
        })
        @GetMapping("/{id}")
        public ResponseEntity<ApiResponse<EventResponse>> getEventById(
                        @Parameter(description = "UUID of the event", required = true) @PathVariable UUID id) {
                log.info("Fetching event by ID: {}", id);

                EventResponse eventResponse = eventService.getAdminEventById(id);

                return ResponseEntity.ok(ApiResponse.success(eventResponse));
        }

        /**
         * PUT /admin/events/{id}
         * Update event details (partial update) with optional image replacement.
         * - Deletes old images if new ones are provided, then uploads new images.
         * - Cannot change status from published to draft.
         * - Returns updated event.
         */
        @Operation(summary = "Update Event", description = "Update event details with optional image replacement.")
        @ApiResponses(value = {
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Event updated successfully"),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Event not found", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
        })
        @PutMapping(path = "/{id}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
        public ResponseEntity<ApiResponse<EventResponse>> updateEvent(
                        @Parameter(description = "UUID of the event", required = true) @PathVariable UUID id,
                        @Parameter(description = "Event Title") @RequestParam(value = "title", required = false) String title,
                        @Parameter(description = "Speaker Name") @RequestParam(value = "speaker", required = false) String speaker,
                        @Parameter(description = "Event Date (ISO-8601, e.g. 2025-02-15T18:00:00)") @RequestParam(value = "date", required = false) String date,
                        @Parameter(description = "Event End (ISO-8601, e.g. 2025-02-15T20:00:00). Omit to keep, send empty to clear") @RequestParam(value = "endDate", required = false) String endDate,
                        @Parameter(description = "Event/Registration Link") @RequestParam(value = "link", required = false) String link,
                        @Parameter(description = "Event Description") @RequestParam(value = "description", required = false) String description,
                        @Parameter(description = "Event Venue") @RequestParam(value = "venue", required = false) String venue,
                        @Parameter(description = "Status (draft, published)") @RequestParam(value = "status", required = false) String status,
                        @Parameter(description = "Show in the app (default true)") @RequestParam(value = "showOnApp", required = false) Boolean showOnApp,
                        @Parameter(description = "Show on the masjid website (default true)") @RequestParam(value = "showOnWebsite", required = false) Boolean showOnWebsite,
                        @Parameter(description = "Show on the masjid TV (default true)") @RequestParam(value = "showOnTv", required = false) Boolean showOnTv,
                        @Parameter(description = "New Images to replace old ones") @RequestPart(value = "images", required = false) List<MultipartFile> images,
                        @Parameter(description = "Repeating event: also change every later occurrence. A new time moves each to that time on its own day") @RequestParam(value = "applyToFollowing", required = false, defaultValue = "false") boolean applyToFollowing,
                        @Parameter(description = "Event type; omit to keep, send empty to clear") @RequestParam(value = "type", required = false) String type,
                        @Parameter(description = "Live event shown in the app: send everyone an \"Event updated\" push") @RequestParam(value = "notifyMembers", required = false, defaultValue = "false") boolean notifyMembers,
                        HttpServletRequest httpRequest) {

                log.info("Received request to update event. id={}, title={}", id, title);

                UpdateEventRequest request = new UpdateEventRequest();
                request.setTitle(title);
                request.setSpeaker(speaker);
                request.setDate(date);
                request.setEndDate(endDate);
                request.setLink(link);
                request.setDescription(description);
                request.setVenue(venue);
                request.setStatus(status);
                request.setShowOnApp(showOnApp);
                request.setShowOnWebsite(showOnWebsite);
                request.setShowOnTv(showOnTv);
                request.setApplyToFollowing(applyToFollowing);
                request.setType(type);
                request.setNotifyMembers(notifyMembers);
                validate(request);

                String ipAddress = httpRequest.getRemoteAddr();
                String userAgent = httpRequest.getHeader("User-Agent");

                EventResponse updated = eventService.updateEvent(id, request, images,
                                authRequestContainer.getAdminUser(), ipAddress,
                                userAgent);

                return ResponseEntity.ok(ApiResponse.success(updated));
        }

        /**
         * DELETE /admin/events/{id}
         * Delete a cancelled event (soft delete).
         */
        @Operation(summary = "Delete Event", description = "Soft delete an event. Only events with 'cancelled' status can be deleted.")
        @ApiResponses(value = {
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Event deleted successfully"),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "401", description = "Unauthorized", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "403", description = "Forbidden", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Event not found", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "409", description = "Conflict - Event status is not CANCELLED", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
        })
        @DeleteMapping("/{id}")
        @PreAuthorize("hasRole('admin') or hasRole('super_admin')")
        public ResponseEntity<ApiResponse<UUID>> deleteEvent(
                        @Parameter(description = "UUID of the event", required = true) @PathVariable UUID id,
                        @Parameter(description = "Repeating event: also delete every later occurrence and stop the repeat") @RequestParam(value = "andFollowing", required = false, defaultValue = "false") boolean andFollowing) {
                log.info("Received request to delete event: {}, andFollowing={}", id, andFollowing);
                eventService.deleteEvent(id, authRequestContainer.getAdminUser(), andFollowing);
                return ResponseEntity.ok(ApiResponse.success(id));
        }

        public static class StatusUpdateRequest {
                @jakarta.validation.constraints.NotBlank(message = "Status is required")
                public String status;
        }

        /**
         * PATCH /admin/events/{id}/status
         * Change the status of an event.
         */
        @Operation(summary = "Change Event Status", description = "Update the status for a specific event (e.g., draft to published). Cannot change from published back to draft.")
        @ApiResponses(value = {
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Event status updated successfully"),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Invalid status transition", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class))),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Event not found", content = @Content(schema = @Schema(implementation = com.masjidapp.exception.GlobalExceptionHandler.ErrorResponse.class)))
        })
        @PatchMapping("/{id}/status")
        public ResponseEntity<ApiResponse<EventResponse>> changeEventStatus(
                        @Parameter(description = "UUID of the event", required = true) @PathVariable UUID id,
                        @Valid @RequestBody StatusUpdateRequest request,
                        HttpServletRequest httpRequest) {

                log.info("Received request to change event status. id={}, newStatus={}", id, request.status);

                String ipAddress = httpRequest.getRemoteAddr();
                String userAgent = httpRequest.getHeader("User-Agent");

                EventResponse updated = eventService.changeEventStatus(id, request.status,
                                authRequestContainer.getAdminUser(), ipAddress, userAgent);

                return ResponseEntity.ok(ApiResponse.success(updated));
        }
        /** Body of POST /admin/events/{id}/cancel. */
        public record CancelRequest(
                        @Schema(description = "Shown to members, at most 500 characters") String reason,
                        @Schema(description = "Tell members with a push (default true; only for published events shown in the app)") Boolean notifyMembers,
                        @Schema(description = "Repeating event: also cancel every later occurrence and stop the repeat") Boolean andFollowing) {
        }

        @Operation(summary = "Cancel Event", description = "Marks the event cancelled with an optional reason and, for a published event, sends one push to members. The event stays visible with status cancelled. 400 if it is already cancelled or has happened.")
        @PostMapping("/{id}/cancel")
        public ResponseEntity<ApiResponse<EventResponse>> cancelEvent(
                        @Parameter(description = "UUID of the event", required = true) @PathVariable UUID id,
                        @org.springframework.web.bind.annotation.RequestBody(required = false) CancelRequest body,
                        HttpServletRequest httpRequest) {
                CancelRequest request = body == null ? new CancelRequest(null, null, null) : body;
                log.info("Received request to cancel event. id={}, andFollowing={}", id, request.andFollowing());
                EventResponse cancelled = eventService.cancelEvent(id, request.reason(),
                                !Boolean.FALSE.equals(request.notifyMembers()), Boolean.TRUE.equals(request.andFollowing()),
                                authRequestContainer.getAdminUser(), httpRequest.getRemoteAddr(),
                                httpRequest.getHeader("User-Agent"));
                return ResponseEntity.ok(ApiResponse.success(cancelled));
        }

        /**
         * POST /admin/events/{id}/notify
         * Send a push notification for a published event to all registered devices.
         */
        @Operation(summary = "Send Event Notification",
                description = "Send a push notification for a published event to all registered mobile devices.")
        @ApiResponses(value = {
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "200", description = "Notification sent successfully"),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "400", description = "Event is not published"),
                        @io.swagger.v3.oas.annotations.responses.ApiResponse(responseCode = "404", description = "Event not found")
        })
        @PostMapping("/{id}/notify")
        public ResponseEntity<ApiResponse<Map<String, Object>>> notifyEvent(
                        @Parameter(description = "UUID of the event", required = true) @PathVariable UUID id) {

                log.info("Received request to notify event. id={}", id);

                int notifiedCount = eventService.notifyEvent(id);

                Map<String, Object> result = new HashMap<>();
                result.put("devicesNotified", notifiedCount);
                result.put("eventId", id);

                return ResponseEntity.ok(ApiResponse.success(result));
        }

        private Map<String, Object> buildPagination(Page<?> page) {
                Map<String, Object> pagination = new HashMap<>();
                pagination.put("page", page.getNumber());
                pagination.put("size", page.getSize());
                pagination.put("totalElements", page.getTotalElements());
                pagination.put("totalPages", page.getTotalPages());
                pagination.put("hasNext", page.hasNext());
                pagination.put("hasPrevious", page.hasPrevious());
                return pagination;
        }
}

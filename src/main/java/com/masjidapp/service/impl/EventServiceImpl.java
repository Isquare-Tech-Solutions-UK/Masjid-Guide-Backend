package com.masjidapp.service.impl;

import com.masjidapp.entity.Channel;
import com.masjidapp.entity.ChannelFlags;

import com.masjidapp.dto.request.CreateEventRequest;
import com.masjidapp.dto.request.UpdateEventRequest;
import com.masjidapp.dto.response.EventResponse;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Event;
import com.masjidapp.entity.EventStatus;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.EventRepository;
import com.masjidapp.service.AuditLogService;
import com.masjidapp.service.EventService;
import com.masjidapp.push.PushTopic;
import com.masjidapp.service.FcmService;
import com.masjidapp.service.S3Service;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class EventServiceImpl implements EventService {

    private final EventRepository eventRepository;
    private final S3Service s3Service;
    private final AuditLogService auditLogService;
    private final FcmService fcmService;
    private final com.masjidapp.events.EventSeriesService eventSeriesService;
    private final com.masjidapp.tenant.CurrentMasjid currentMasjid;
    private final com.masjidapp.events.EventTypeService eventTypeService;
    private final jakarta.validation.Validator validator;

    @Override
    @Transactional
    public EventResponse createEvent(CreateEventRequest request, List<MultipartFile> images, AdminUser createdBy) {
        log.debug("Creating event. title={}, speaker={}, createdBy={}",
                request.getTitle(), request.getSpeaker(), createdBy.getEmail());

        LocalDateTime eventDate = parseDate(request.getDate());
        LocalDateTime eventEndDate = StringUtils.hasText(request.getEndDate()) ? parseDate(request.getEndDate()) : null;
        validateEndDate(eventDate, eventEndDate);
        EventStatus status = resolveStatus(request.getStatus());
        com.masjidapp.events.RepeatRequest repeat = request.repeatRequest();
        if (repeat.repeats()) {
            repeat.toSeries(eventDate.toLocalDate()); // check the rule before uploading anything
        }

        // Upload images, then make sure they are removed again if the event is
        // not actually persisted (save or commit failure), so no file is orphaned.
        List<String> imageUrls = s3Service.uploadEventImages(images);
        runAfterTransaction(
                null,
                () -> deleteImagesQuietly(imageUrls, "rollback of event create"));

        Event event = Event.builder()
                .title(request.getTitle())
                .speaker(nullToEmpty(request.getSpeaker()))
                .date(eventDate)
                .endDate(eventEndDate)
                .link(request.getLink())
                .images(imageUrls)
                .description(nullToEmpty(request.getDescription()))
                .venue(nullToEmpty(request.getVenue()))
                .eventType(eventTypeService.resolve(request.getType()))
                .status(status)
                .createdBy(createdBy)
                .channels(ChannelFlags.everywhere().with(
                        request.getShowOnApp(), request.getShowOnWebsite(), request.getShowOnTv()))
                .build();

        if (status == EventStatus.published) {
            event.setPublishedAt(LocalDateTime.now());
        }

        Event saved = eventRepository.save(event);
        if (repeat.repeats()) {
            eventSeriesService.start(saved, repeat, LocalDate.now(currentMasjid.zone()));
        }
        if (saved.getStatus() == EventStatus.published) {
            sendPublished(saved, false);
        }

        log.info("Event created successfully. id={}, title={}, status={}",
                saved.getId(), saved.getTitle(), saved.getStatus());

        return EventResponse.fromEntity(saved);
    }

    /**
     * Update an existing event by ID.
     * - Supports partial updates (only non-null fields are applied).
     * - Handles image replacement: deletes old images from S3, uploads new ones.
     * - Enforces status rule: cannot revert from published back to draft.
     * - Sets publishedAt timestamp when event is first published.
     * - Records an audit trail via AuditLogService.
     */
    @Override
    @Transactional
    public EventResponse updateEvent(
            UUID eventId,
            UpdateEventRequest request,
            List<MultipartFile> newImages,
            AdminUser updatedBy,
            String ipAddress,
            String userAgent) {

        log.debug("Updating event. id={}, updatedBy={}", eventId,
                updatedBy != null ? updatedBy.getEmail() : "unknown");

        // 1. Fetch existing event
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> {
                    log.warn("Update failed: Event not found. id={}", eventId);
                    return new ResourceNotFoundException("Event not found with id: " + eventId);
                });

        // 2. Snapshot old state for audit log
        Event oldSnapshot = snapshotEvent(event);
        LocalDateTime originalDate = event.getDate();
        boolean wasPublished = event.getStatus() == EventStatus.published;

        // 3. Apply partial field updates (only non-null / non-blank values)
        applyDetails(event, request);
        if (StringUtils.hasText(request.getDate())) {
            LocalDateTime newDate = parseDate(request.getDate());
            if (!newDate.equals(event.getDate())) {
                event.setReminderSentAt(null); // remind again for the new time
            }
            event.setDate(newDate);
        }
        // null = leave unchanged, empty = clear
        if (request.getEndDate() != null) {
            event.setEndDate(StringUtils.hasText(request.getEndDate()) ? parseDate(request.getEndDate()) : null);
        }
        validateEndDate(event.getDate(), event.getEndDate());

        // 4. Validate and apply status change
        if (StringUtils.hasText(request.getStatus())) {
            EventStatus requestedStatus = resolveStatus(request.getStatus());
            EventStatus currentStatus = event.getStatus();

            // Business rule: cannot revert from published back to draft
            if (currentStatus == EventStatus.published && requestedStatus == EventStatus.draft) {
                log.warn("Invalid status transition: published -> draft. eventId={}", eventId);
                throw new IllegalArgumentException(
                        "Cannot change event status from 'published' back to 'draft'");
            }

            // Set publishedAt when event is first published
            if (requestedStatus == EventStatus.published && currentStatus != EventStatus.published) {
                requireReadyToPublish(event);
                event.setPublishedAt(LocalDateTime.now());
                log.info("Event published for the first time. id={}", eventId);
            }

            event.setStatus(requestedStatus);
        }

        // 5. Handle image replacement (upload new → save → delete old only on commit).
        // Old images must survive any failure, because a rolled-back event still
        // points at them; new uploads are removed again if the change is not committed.
        // Occurrences of a repeating event share image files, so an old image is
        // deleted only once no event shows it any more.
        boolean hasNewImages = newImages != null && !newImages.isEmpty();
        List<String> uploadedUrls = List.of();
        List<String> replacedImages = List.of();
        if (hasNewImages) {
            uploadedUrls = s3Service.uploadEventImages(newImages);
            if (uploadedUrls.isEmpty()) {
                // Only empty parts were sent: treat as "image unchanged".
                log.debug("No non-empty images uploaded; keeping existing images. eventId={}", eventId);
            } else {
                List<String> uploaded = uploadedUrls;
                replacedImages = event.getImages() == null ? List.of() : List.copyOf(event.getImages());
                runAfterTransaction(null,
                        () -> deleteImagesQuietly(uploaded, "rollback of event update " + eventId));
                event.setImages(new java.util.ArrayList<>(uploadedUrls));
                log.info("Uploaded {} new image(s) for eventId={}", uploadedUrls.size(), eventId);
            }
        }

        // 6. Save the updated event, and the later occurrences when asked
        Event saved = eventRepository.save(event);
        log.info("Event updated successfully. id={}, status={}", saved.getId(), saved.getStatus());
        if (request.isApplyToFollowing() && saved.getSeries() != null) {
            applyToFollowing(saved, originalDate, request, uploadedUrls);
        }
        if (!replacedImages.isEmpty()) {
            eventRepository.flush();
            List<String> unused = replacedImages.stream().filter(url -> !eventRepository.isImageInUse(url)).toList();
            runAfterTransaction(
                    () -> deleteImagesQuietly(unused, "replaced on event update " + eventId), null);
        }

        // 7. Record audit trail
        auditLogService.logEventUpdate(updatedBy, oldSnapshot, saved, ipAddress, userAgent);

        // 8. Tell people: always when it is first published, on request when a live event changes
        if (saved.getStatus() == EventStatus.published && (!wasPublished || request.isNotifyMembers())) {
            sendPublished(saved, wasPublished);
        }

        return EventResponse.forAdmin(saved);
    }

    /**
     * Get all paginated events with filters.
     */
    @Override
    @Transactional(readOnly = true)
    public Page<EventResponse> getAdminEvents(
            String status,
            Boolean upcoming,
            Boolean past,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String search,
            boolean collapseSeries,
            Pageable pageable) {

        log.debug("Fetching all events - status={}, upcoming={}, past={}, startDate={}, endDate={}, search={}, page={}, size={}",
                status, upcoming, past, startDate, endDate, search, pageable.getPageNumber(), pageable.getPageSize());

        List<Event> allEvents = eventRepository.findAll();
        LocalDateTime now = LocalDateTime.now(currentMasjid.zone());

        // Parse status for filtering (do NOT throw on invalid, just ignore)
        final EventStatus statusFilter;
        if (StringUtils.hasText(status)) {
            EventStatus parsed = null;
            try {
                parsed = EventStatus.valueOf(status.trim().toLowerCase());
            } catch (IllegalArgumentException ex) {
                log.warn("Ignoring invalid status filter value: {}", status);
            }
            statusFilter = parsed;
        } else {
            statusFilter = null;
        }

        // Filter in-memory then paginate
        List<Event> filtered = allEvents.stream()
                // status / upcoming / past
                .filter(event -> {
                    if (statusFilter != null && effectiveStatus(event, now) != statusFilter) {
                        return false;
                    }
                    if (Boolean.TRUE.equals(upcoming)) {
                        return !event.getDate().isBefore(now);
                    }
                    if (Boolean.TRUE.equals(past)) {
                        return event.getDate().isBefore(now);
                    }
                    return true;
                })
                // date range
                .filter(event -> {
                    if (startDate != null && endDate != null) {
                        return !event.getDate().isBefore(startDate) && !event.getDate().isAfter(endDate);
                    }
                    return true;
                })
                // search title or description
                .filter(event -> matchesSearch(event, search))
                .sorted(listOrder(now))
                .collect(Collectors.toList());
        if (collapseSeries) {
            // Placed by the occurrence shown (the next one), not the series' last.
            filtered = collapseSeries(filtered, now).stream()
                    .sorted(listOrder(now))
                    .collect(Collectors.toList());
        }

        int total = filtered.size();
        int pageNumber = pageable.getPageNumber();
        int pageSize = pageable.getPageSize();

        int fromIndex = Math.max(pageNumber * pageSize, 0);
        int toIndex = Math.min(fromIndex + pageSize, total);

        List<EventResponse> content;
        if (fromIndex >= total) {
            content = List.of();
        } else {
            content = filtered.subList(fromIndex, toIndex).stream()
                    .map(EventResponse::forAdmin)
                    .collect(Collectors.toList());
        }

        return new PageImpl<>(content, pageable, total);
    }

    /**
     * Get published events for members (API key protected).
     */
    @Override
    @Transactional(readOnly = true)
    public Page<EventResponse> getMemberEvents(
            Boolean upcoming,
            Boolean past,
            LocalDateTime startDate,
            LocalDateTime endDate,
            Channel channel,
            boolean includeCancelled,
            boolean collapseSeries,
            Pageable pageable) {

        log.debug("Fetching member events - upcoming={}, past={}, startDate={}, endDate={}, page={}, size={}",
                upcoming, past, startDate, endDate, pageable.getPageNumber(), pageable.getPageSize());

        List<Event> allEvents = eventRepository.findAll();
        LocalDateTime now = LocalDateTime.now(currentMasjid.zone());

        List<Event> filtered = allEvents.stream()
                // published events, and on request ones cancelled after publishing
                .filter(event -> event.getStatus() == EventStatus.published
                        || (includeCancelled && event.getStatus() == EventStatus.cancelled && event.getPublishedAt() != null))
                .filter(event -> event.getChannels().shownOn(channel))
                // upcoming / past
                .filter(event -> {
                    if (Boolean.TRUE.equals(upcoming)) {
                        return !event.getDate().isBefore(now);
                    }
                    if (Boolean.TRUE.equals(past)) {
                        return event.getDate().isBefore(now);
                    }
                    return true;
                })
                // date range
                .filter(event -> {
                    if (startDate != null && endDate != null) {
                        return !event.getDate().isBefore(startDate) && !event.getDate().isAfter(endDate);
                    }
                    return true;
                })
                .sorted(listOrder(now))
                .collect(Collectors.toList());
        if (collapseSeries) {
            filtered = collapseSeries(filtered, now);
        }

        int total = filtered.size();
        int pageNumber = pageable.getPageNumber();
        int pageSize = pageable.getPageSize();

        int fromIndex = Math.max(pageNumber * pageSize, 0);
        int toIndex = Math.min(fromIndex + pageSize, total);

        List<EventResponse> content;
        if (fromIndex >= total) {
            content = List.of();
        } else {
            content = filtered.subList(fromIndex, toIndex).stream()
                    .map(EventResponse::fromEntity)
                    .collect(Collectors.toList());
        }

        return new PageImpl<>(content, pageable, total);
    }

    /**
     * Keeps one occurrence of each repeating event, where its first occurrence stood in
     * {@code events}: the next one not yet over and not cancelled, else the next one not yet
     * over, else the last one. One-off events stay as they are.
     */
    /**
     * The order of every event list (MG-218, B6): events not over yet first, soonest first;
     * then past ones, the latest day first. Within one day, always by start time, earliest
     * first, so 10:00 comes before 19:30 whenever each was added.
     */
    static Comparator<Event> listOrder(LocalDateTime now) {
        java.util.function.Predicate<Event> over =
                e -> (e.getEndDate() != null ? e.getEndDate() : e.getDate()).isBefore(now);
        Comparator<Event> byDay = Comparator.comparing(e -> e.getDate().toLocalDate());
        Comparator<Event> byTime = Comparator.comparing(e -> e.getDate().toLocalTime());
        return Comparator.<Event, Boolean>comparing(over::test)
                .thenComparing((a, b) -> over.test(a) ? byDay.compare(b, a) : byDay.compare(a, b))
                .thenComparing(byTime)
                .thenComparing(Event::getTitle, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER));
    }

    static List<Event> collapseSeries(List<Event> events, LocalDateTime now) {
        Map<UUID, List<Event>> bySeries = new HashMap<>();
        for (Event event : events) {
            if (event.getSeries() != null) {
                bySeries.computeIfAbsent(event.getSeries().getId(), id -> new ArrayList<>()).add(event);
            }
        }
        Set<UUID> placed = new HashSet<>();
        List<Event> collapsed = new ArrayList<>();
        for (Event event : events) {
            if (event.getSeries() == null) {
                collapsed.add(event);
            } else if (placed.add(event.getSeries().getId())) {
                collapsed.add(representative(bySeries.get(event.getSeries().getId()), now));
            }
        }
        return collapsed;
    }

    private static Event representative(List<Event> occurrences, LocalDateTime now) {
        Comparator<Event> byDate = Comparator.comparing(Event::getDate);
        java.util.function.Predicate<Event> notOver = e -> !(e.getEndDate() != null ? e.getEndDate() : e.getDate()).isBefore(now);
        return occurrences.stream()
                .filter(notOver)
                .filter(e -> e.getStatus() != EventStatus.cancelled)
                .min(byDate)
                .or(() -> occurrences.stream().filter(notOver).min(byDate))
                .orElseGet(() -> occurrences.stream().max(byDate).orElseThrow());
    }

    @Override
    @Transactional(readOnly = true)
    public EventResponse getEventById(UUID eventId) {
        log.debug("Fetching event by ID={} ", eventId);

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> {
                    log.warn("Event not found with id: {}", eventId);
                    return new ResourceNotFoundException("Event not found with id: " + eventId);
                });

        log.info("Event retrieved successfully. id={}, title={}", event.getId(), event.getTitle());
        return EventResponse.fromEntity(event);
    }

    @Override
    @Transactional(readOnly = true)
    public EventResponse getAdminEventById(UUID eventId) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found with id: " + eventId));
        return EventResponse.forAdmin(event);
    }

    @Override
    @Transactional
    public int notifyEvent(UUID eventId) {
        log.debug("Sending push notification for event. id={}", eventId);

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found with id: " + eventId));

        if (event.getStatus() != EventStatus.published) {
            throw new IllegalArgumentException("Only published events can be notified. Current status: " + event.getStatus());
        }

        String body = String.format("Join us on %s at %s",
                event.getDate().toLocalDate(),
                event.getVenue());

        Map<String, String> data = new HashMap<>();
        data.put("type", "event");
        data.put("id", event.getId().toString());

        fcmService.sendToTopic(PushTopic.EVENTS.forCurrentMasjid(), event.getTitle(), body, data);

        event.setNotificationSent(true);
        event.setNotificationSentAt(LocalDateTime.now());
        eventRepository.save(event);

        log.info("Event notification sent via topic. id={}", eventId);
        return 1;
    }

    /**
     * Runs storage clean-up once the surrounding transaction has finished.
     * <p>
     * This must hook the real outcome rather than wrap {@code save()} in a
     * try/catch: the SQL is usually only flushed at commit, after the service
     * method has returned, so a failing INSERT/UPDATE never reaches a catch
     * block inside the method.
     *
     * @param onCommit   run if the transaction committed (may be null)
     * @param onRollback run if it rolled back or ended in an unknown state (may be null)
     */
    @Override
    @Transactional
    public EventResponse cancelEvent(UUID eventId, String reason, boolean notify, boolean andFollowing,
                                     AdminUser cancelledBy, String ipAddress, String userAgent) {
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found with id: " + eventId));
        if (event.getStatus() == EventStatus.cancelled) {
            throw new IllegalArgumentException("This event is already cancelled");
        }
        LocalDateTime now = LocalDateTime.now(currentMasjid.zone());
        LocalDateTime end = event.getEndDate() != null ? event.getEndDate() : event.getDate();
        if (event.getStatus() == EventStatus.completed || end.isBefore(now)) {
            throw new IllegalArgumentException("This event has already happened");
        }
        String why = StringUtils.hasText(reason) ? reason.trim() : null;
        if (why != null && why.length() > 500) {
            throw new IllegalArgumentException("Reason must be at most 500 characters");
        }

        List<Event> cancelled = new java.util.ArrayList<>();
        cancelled.add(event);
        if (andFollowing && event.getSeries() != null) {
            eventRepository.findBySeriesIdAndDateAfterOrderByDateAsc(event.getSeries().getId(), event.getDate())
                    .stream()
                    .filter(e -> e.getStatus() != EventStatus.cancelled && e.getStatus() != EventStatus.completed)
                    .forEach(cancelled::add);
            eventSeriesService.endBefore(event.getSeries(), event.getDate().toLocalDate().plusDays(1));
        }
        boolean wasPublished = event.getStatus() == EventStatus.published;
        Event oldSnapshot = snapshotEvent(event);
        LocalDateTime cancelledAt = LocalDateTime.now();
        String cancelledByName = cancelledBy != null ? cancelledBy.getFullName() : null;
        for (Event e : cancelled) {
            e.setStatus(EventStatus.cancelled);
            e.setCancelledAt(cancelledAt);
            e.setCancelReason(why);
            e.setCancelledByName(cancelledByName);
        }
        eventRepository.saveAll(cancelled);
        auditLogService.logEventUpdate(cancelledBy, oldSnapshot, event, ipAddress, userAgent);
        log.info("Event cancelled. id={}, occurrences={}, notify={}", eventId, cancelled.size(), notify);

        // Members only heard of published events, so only those get a push.
        if (notify && wasPublished && event.getChannels().isApp()) {
            sendCancellation(event, why, cancelled.size() > 1);
        }
        return EventResponse.forAdmin(event);
    }

    private void sendCancellation(Event event, String reason, boolean andFollowing) {
        java.time.format.DateTimeFormatter day = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM", java.util.Locale.UK);
        java.time.format.DateTimeFormatter time = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.UK);
        String when = andFollowing
                ? "From " + day.format(event.getDate()) + ", every session is cancelled."
                : day.format(event.getDate()) + " at " + time.format(event.getDate()).toLowerCase(java.util.Locale.UK)
                        + " is cancelled.";
        String body = reason == null ? when : when + " " + reason;
        Map<String, String> data = new HashMap<>();
        data.put("type", "event_cancelled");
        data.put("id", event.getId().toString());
        try {
            fcmService.sendToTopic(PushTopic.EVENTS.forCurrentMasjid(), "Cancelled: " + event.getTitle(), body, data);
            event.setNotificationSent(true);
            event.setNotificationSentAt(LocalDateTime.now());
            eventRepository.save(event);
        } catch (Exception e) {
            // The cancellation stands even if the push fails.
            log.error("Cancellation push failed. eventId={}, error={}", event.getId(), e.getMessage(), e);
        }
    }

    /** Title, speaker, link, description, venue and channels: the parts every occurrence shares. */
    private void applyDetails(Event event, UpdateEventRequest request) {
        if (StringUtils.hasText(request.getTitle())) {
            event.setTitle(request.getTitle());
        }
        if (StringUtils.hasText(request.getSpeaker())) {
            event.setSpeaker(request.getSpeaker());
        }
        if (StringUtils.hasText(request.getLink())) {
            event.setLink(request.getLink());
        }
        if (StringUtils.hasText(request.getDescription())) {
            event.setDescription(request.getDescription());
        }
        if (StringUtils.hasText(request.getVenue())) {
            event.setVenue(request.getVenue());
        }
        if (request.getType() != null) {
            event.setEventType(eventTypeService.resolve(request.getType()));
        }
        event.setChannels(event.getChannels().with(
                request.getShowOnApp(), request.getShowOnWebsite(), request.getShowOnTv()));
    }

    /**
     * Copies an occurrence's change to every later occurrence of its series. A new
     * time or length moves each to the same time on its own day; the day is kept.
     */
    private void applyToFollowing(Event edited, LocalDateTime originalDate, UpdateEventRequest request,
                                  List<String> uploadedUrls) {
        boolean timeChanged = StringUtils.hasText(request.getDate()) || request.getEndDate() != null;
        java.time.Duration length = edited.getEndDate() == null ? null
                : java.time.Duration.between(edited.getDate(), edited.getEndDate());
        EventStatus requested = StringUtils.hasText(request.getStatus()) ? resolveStatus(request.getStatus()) : null;
        List<Event> later = eventRepository.findBySeriesIdAndDateAfterOrderByDateAsc(
                edited.getSeries().getId(), originalDate);
        for (Event occurrence : later) {
            if (occurrence.getId().equals(edited.getId())) {
                continue;
            }
            applyDetails(occurrence, request);
            if (requested != null && !(occurrence.getStatus() == EventStatus.published && requested == EventStatus.draft)) {
                if (requested == EventStatus.published && occurrence.getStatus() != EventStatus.published) {
                    occurrence.setPublishedAt(LocalDateTime.now());
                }
                occurrence.setStatus(requested);
            }
            if (!uploadedUrls.isEmpty()) {
                occurrence.setImages(new java.util.ArrayList<>(uploadedUrls));
            }
            if (timeChanged) {
                LocalDateTime moved = occurrence.getDate().toLocalDate().atTime(edited.getDate().toLocalTime());
                if (!moved.equals(occurrence.getDate())) {
                    occurrence.setReminderSentAt(null);
                }
                occurrence.setDate(moved);
                occurrence.setEndDate(length == null ? null : occurrence.getDate().plus(length));
            }
        }
        eventRepository.saveAll(later);
        log.info("Applied event change to {} later occurrence(s). eventId={}, seriesId={}",
                later.size(), edited.getId(), edited.getSeries().getId());
    }

    private void runAfterTransaction(Runnable onCommit, Runnable onRollback) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            // Not expected (callers are @Transactional), but never leave files
            // orphaned or prematurely deleted because of it: the caller has
            // nothing left to roll back, so treat reaching here as committed.
            log.warn("No active transaction synchronization; running commit clean-up immediately");
            if (onCommit != null) {
                onCommit.run();
            }
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                Runnable action = status == STATUS_COMMITTED ? onCommit : onRollback;
                if (action != null) {
                    action.run();
                }
            }
        });
    }

    /**
     * Best-effort delete used for clean-up after a transaction outcome. A failure
     * here must not turn a successful save into an error (or mask the original
     * error on rollback), so it is logged instead of thrown.
     */
    private void deleteImagesQuietly(List<String> imageUrls, String reason) {
        if (imageUrls == null || imageUrls.isEmpty()) {
            return;
        }
        for (String url : imageUrls) {
            try {
                s3Service.deleteEventImages(List.of(url));
            } catch (Exception ex) {
                log.error("Image clean-up failed; file may be orphaned. reason={}, url={}, error={}",
                        reason, url, ex.getMessage(), ex);
            }
        }
        log.info("Image clean-up done. reason={}, count={}", reason, imageUrls.size());
    }

    private LocalDateTime parseDate(String date) {
        try {
            return LocalDateTime.parse(date, DateTimeFormatter.ISO_DATE_TIME);
        } catch (DateTimeParseException ex) {
            log.error("Invalid date format for event. value={}", date);
            throw new IllegalArgumentException("Invalid date format. Expected ISO-8601, e.g. 2025-02-15T18:00:00");
        }
    }

    private void validateEndDate(LocalDateTime date, LocalDateTime endDate) {
        if (endDate != null && !endDate.isAfter(date)) {
            throw new IllegalArgumentException("End time must be after start time");
        }
    }

    /** A draft is saved with just a title and date; publishing it needs the rest (MG-218, B12). */
    private void requireReadyToPublish(Event event) {
        CreateEventRequest check = CreateEventRequest.forPublishCheck(
                event.getSpeaker(), event.getDescription(), event.getVenue());
        java.util.Set<jakarta.validation.ConstraintViolation<CreateEventRequest>> violations =
                validator.validate(check, CreateEventRequest.Publish.class);
        if (!violations.isEmpty()) {
            throw new jakarta.validation.ConstraintViolationException(violations);
        }
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private EventStatus resolveStatus(String status) {
        if (!StringUtils.hasText(status)) {
            return EventStatus.draft;
        }
        try {
            // compare in lowercase to match DB enum values
            return EventStatus.valueOf(status.trim().toLowerCase());
        } catch (IllegalArgumentException ex) {
            log.error("Invalid event status provided. value={}", status);
            throw new IllegalArgumentException("Invalid status. Allowed values: draft, published");
        }
    }

    /**
     * Creates a shallow copy of an Event to snapshot its state before updates.
     * Used by the audit log to record what changed.
     */
    private Event snapshotEvent(Event event) {
        return Event.builder()
                .id(event.getId())
                .title(event.getTitle())
                .speaker(event.getSpeaker())
                .date(event.getDate())
                .endDate(event.getEndDate())
                .link(event.getLink())
                .images(event.getImages() != null ? new java.util.ArrayList<>(event.getImages())
                        : new java.util.ArrayList<>())
                .description(event.getDescription())
                .venue(event.getVenue())
                .status(event.getStatus())
                .channels(event.getChannels())
                .createdBy(event.getCreatedBy())
                .publishedAt(event.getPublishedAt())
                .createdAt(event.getCreatedAt())
                .updatedAt(event.getUpdatedAt())
                .build();
    }

    @Override
    @Transactional
    public void deleteEvent(UUID eventId, AdminUser deletedBy, boolean andFollowing) {
        log.debug("Deleting event. id={}, deletedBy={}", eventId, deletedBy.getEmail());
        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new com.masjidapp.exception.EventNotFoundException("Event not found with id: " + eventId));

        // Soft delete
        event.setDeleted(true);
        event.setDeletedAt(LocalDateTime.now());
        event.setDeletedBy(deletedBy);
        eventRepository.save(event);

        if (andFollowing && event.getSeries() != null) {
            List<Event> later = eventRepository.findBySeriesIdAndDateAfterOrderByDateAsc(
                    event.getSeries().getId(), event.getDate());
            for (Event occurrence : later) {
                occurrence.setDeleted(true);
                occurrence.setDeletedAt(event.getDeletedAt());
                occurrence.setDeletedBy(deletedBy);
            }
            eventRepository.saveAll(later);
            eventSeriesService.endBefore(event.getSeries(), event.getDate().toLocalDate());
            log.info("Deleted {} later occurrence(s) and ended series {}", later.size(), event.getSeries().getId());
        }

        log.info("Event soft-deleted successfully. id={}", eventId);
    }

    @Override
    @Transactional
    public EventResponse changeEventStatus(UUID eventId, String statusRaw, AdminUser updatedBy, String ipAddress, String userAgent) {
        log.debug("Changing event status. id={}, newStatus={}, updatedBy={}", eventId, statusRaw, updatedBy.getEmail());

        Event event = eventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("Event not found with id: " + eventId));

        Event oldSnapshot = snapshotEvent(event);
        EventStatus requestedStatus = resolveStatus(statusRaw);
        EventStatus currentStatus = event.getStatus();

        if (currentStatus == EventStatus.published && requestedStatus == EventStatus.draft) {
            throw new IllegalArgumentException("Cannot change event status from 'published' back to 'draft'");
        }

        if (requestedStatus == EventStatus.published && currentStatus != EventStatus.published) {
            requireReadyToPublish(event);
            event.setPublishedAt(LocalDateTime.now());
        }

        event.setStatus(requestedStatus);
        Event saved = eventRepository.save(event);
        
        auditLogService.logEventUpdate(updatedBy, oldSnapshot, saved, ipAddress, userAgent);
        log.info("Event status changed successfully. id={}, status={}", eventId, saved.getStatus());

        if (requestedStatus == EventStatus.published && currentStatus != EventStatus.published) {
            sendPublished(saved, false);
        }
        return EventResponse.forAdmin(saved);
    }

    /**
     * One push to everyone with the app: "New event: …" when an event is first
     * published, "Event updated: …" when a live one changes and the admin asked
     * to tell people. Only for events shown in the app; a failed push never
     * undoes the save.
     */
    private void sendPublished(Event event, boolean updated) {
        if (event.getChannels() != null && !event.getChannels().isApp()) {
            return;
        }
        String when = java.time.format.DateTimeFormatter.ofPattern("EEE d MMM, HH:mm", java.util.Locale.UK).format(event.getDate());
        String body = StringUtils.hasText(event.getVenue()) ? when + " · " + event.getVenue() : when;
        Map<String, String> data = new HashMap<>();
        data.put("type", "event");
        data.put("id", event.getId().toString());
        try {
            fcmService.sendToTopic(PushTopic.EVENTS.forCurrentMasjid(),
                    (updated ? "Event updated: " : "New event: ") + event.getTitle(), body, data);
            event.setNotificationSent(true);
            event.setNotificationSentAt(LocalDateTime.now());
            eventRepository.save(event);
        } catch (Exception e) {
            log.error("Event push failed. eventId={}, error={}", event.getId(), e.getMessage(), e);
        }
    }

    /** What the admin list shows: a published event that has ended reads as completed. */
    static EventStatus effectiveStatus(Event event, LocalDateTime now) {
        if (event.getStatus() == EventStatus.published) {
            LocalDateTime end = event.getEndDate() != null ? event.getEndDate() : event.getDate();
            if (end != null && end.isBefore(now)) {
                return EventStatus.completed;
            }
        }
        return event.getStatus();
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> countAdminEvents(String search, boolean collapseSeries) {
        LocalDateTime now = LocalDateTime.now(currentMasjid.zone());
        Map<String, Long> counts = new java.util.LinkedHashMap<>();
        counts.put("all", 0L);
        for (EventStatus s : EventStatus.values()) {
            counts.put(s.name(), 0L);
        }
        // With collapseSeries, a series is counted once per bucket: its id and the bucket.
        Set<String> counted = new HashSet<>();
        for (Event event : eventRepository.findAll()) {
            if (!matchesSearch(event, search)) {
                continue;
            }
            String status = effectiveStatus(event, now).name();
            UUID series = collapseSeries && event.getSeries() != null ? event.getSeries().getId() : null;
            if (series == null || counted.add(series + "/all")) {
                counts.merge("all", 1L, Long::sum);
            }
            if (series == null || counted.add(series + "/" + status)) {
                counts.merge(status, 1L, Long::sum);
            }
        }
        return counts;
    }

    private static boolean matchesSearch(Event event, String search) {
        if (!StringUtils.hasText(search)) {
            return true;
        }
        String term = search.toLowerCase();
        return (event.getTitle() != null && event.getTitle().toLowerCase().contains(term))
                || (event.getDescription() != null && event.getDescription().toLowerCase().contains(term))
                || (event.getSpeaker() != null && event.getSpeaker().toLowerCase().contains(term))
                || (event.getVenue() != null && event.getVenue().toLowerCase().contains(term));
    }
}



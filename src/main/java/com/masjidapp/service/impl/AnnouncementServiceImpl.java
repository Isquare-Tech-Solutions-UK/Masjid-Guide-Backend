package com.masjidapp.service.impl;

import com.masjidapp.entity.Channel;
import com.masjidapp.entity.ChannelFlags;

import com.masjidapp.dto.request.CreateAnnouncementRequest;
import com.masjidapp.dto.request.UpdateAnnouncementRequest;
import com.masjidapp.dto.response.AnnouncementResponse;
import com.masjidapp.entity.AdminUser;
import com.masjidapp.entity.Announcement;
import com.masjidapp.entity.AnnouncementStatus;
import com.masjidapp.exception.ResourceNotFoundException;
import com.masjidapp.repository.AnnouncementRepository;
import com.masjidapp.service.AnnouncementService;
import com.masjidapp.push.PushTopic;
import com.masjidapp.service.FcmService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class AnnouncementServiceImpl implements AnnouncementService {

    private final AnnouncementRepository announcementRepository;
    private final FcmService fcmService;
    private final com.masjidapp.push.DeviceRepository deviceRepository;
    private final com.masjidapp.tenant.CurrentMasjid currentMasjid;

    static final int MAX_TITLE = 60;
    static final int MAX_MESSAGE = 500;

    @Override
    @Transactional
    public AnnouncementResponse createAnnouncement(CreateAnnouncementRequest request, AdminUser createdBy) {
        log.debug("Creating announcement. title={}, createdBy={}", request.getTitle(), createdBy.getEmail());

        LocalDateTime scheduledAt = parseDate(request.getScheduledAt());
        AnnouncementStatus status = resolveStatus(request.getStatus());

        Announcement announcement = Announcement.builder()
                .title(request.getTitle())
                .message(request.getMessage())
                .scheduledAt(scheduledAt)
                .status(status)
                .createdBy(createdBy)
                .channels(ChannelFlags.everywhere().with(
                        request.getShowOnApp(), request.getShowOnWebsite(), request.getShowOnTv()))
                .important(Boolean.TRUE.equals(request.getImportant()))
                .link(cleanLink(request.getLink()))
                .build();
        validate(announcement);

        Announcement saved = announcementRepository.save(announcement);

        log.info("Announcement created successfully. id={}, title={}, status={}",
                saved.getId(), saved.getTitle(), saved.getStatus());

        if (saved.getStatus() == AnnouncementStatus.sent) {
            markSent(saved, createdBy != null ? createdBy.getFullName() : null);
        }

        return AnnouncementResponse.forAdmin(saved);
    }

    @Override
    @Transactional
    public AnnouncementResponse updateAnnouncement(
            UUID announcementId,
            UpdateAnnouncementRequest request,
            AdminUser updatedBy,
            String ipAddress,
            String userAgent) {

        log.debug("Updating announcement. id={}, updatedBy={}", announcementId,
                updatedBy != null ? updatedBy.getEmail() : "unknown");

        Announcement announcement = announcementRepository.findById(announcementId)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found with id: " + announcementId));

        if (announcement.getStatus() == AnnouncementStatus.sent) {
            throw new IllegalArgumentException("A sent announcement can't be changed. Send a follow-up instead.");
        }
        AnnouncementStatus before = announcement.getStatus();

        if (StringUtils.hasText(request.getTitle())) {
            announcement.setTitle(request.getTitle().trim());
        }
        if (StringUtils.hasText(request.getMessage())) {
            announcement.setMessage(request.getMessage());
        }
        if (StringUtils.hasText(request.getScheduledAt())) {
            announcement.setScheduledAt(parseDate(request.getScheduledAt()));
        }
        announcement.setChannels(announcement.getChannels().with(
                request.getShowOnApp(), request.getShowOnWebsite(), request.getShowOnTv()));
        if (request.getImportant() != null) {
            announcement.setImportant(request.getImportant());
        }
        if (request.getLink() != null) {
            announcement.setLink(cleanLink(request.getLink()));
        }

        if (StringUtils.hasText(request.getStatus())) {
            AnnouncementStatus requestedStatus = resolveStatus(request.getStatus());
            AnnouncementStatus currentStatus = announcement.getStatus();

            if (currentStatus == AnnouncementStatus.sent && requestedStatus != AnnouncementStatus.sent) {
                log.warn("Invalid status transition: sent -> {}. announcementId={}", requestedStatus, announcementId);
                throw new IllegalArgumentException("Cannot change announcement status from 'sent' to something else");
            }

            announcement.setStatus(requestedStatus);
        }

        validate(announcement);
        Announcement saved = announcementRepository.save(announcement);
        log.info("Announcement updated successfully. id={}, status={}", saved.getId(), saved.getStatus());

        // "Send now instead" on a scheduled one, or sending a draft.
        if (saved.getStatus() == AnnouncementStatus.sent && before != AnnouncementStatus.sent) {
            markSent(saved, updatedBy != null ? updatedBy.getFullName() : null);
        }

        return AnnouncementResponse.forAdmin(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AnnouncementResponse> getAdminAnnouncements(
            String status,
            LocalDateTime startDate,
            LocalDateTime endDate,
            String search,
            Pageable pageable) {

        log.debug("Fetching admin announcements - status={}, search={}, page={}", status, search, pageable.getPageNumber());

        List<Announcement> allAnnouncements = announcementRepository.findAll();

        final AnnouncementStatus statusFilter;
        if (StringUtils.hasText(status)) {
            AnnouncementStatus parsed = null;
            try {
                parsed = AnnouncementStatus.valueOf(status.trim().toLowerCase());
            } catch (IllegalArgumentException ex) {
                log.warn("Ignoring invalid status filter value: {}", status);
            }
            statusFilter = parsed;
        } else {
            statusFilter = null;
        }

        List<Announcement> filtered = allAnnouncements.stream()
                .filter(ann -> statusFilter == null || ann.getStatus() == statusFilter)
                .filter(ann -> {
                    if (startDate != null && endDate != null) {
                        return (ann.getScheduledAt() != null) && !ann.getScheduledAt().isBefore(startDate) && !ann.getScheduledAt().isAfter(endDate);
                    }
                    return true;
                })
                .filter(ann -> {
                    if (StringUtils.hasText(search)) {
                        String term = search.toLowerCase();
                        boolean matchesTitle = ann.getTitle() != null && ann.getTitle().toLowerCase().contains(term);
                        boolean matchesMessage = ann.getMessage() != null && ann.getMessage().toLowerCase().contains(term);
                        return matchesTitle || matchesMessage;
                    }
                    return true;
                })
                // Use creation date if scheduled at is null to ensure a stable sort
                .sorted(Comparator.comparing(AnnouncementServiceImpl::listTime).reversed())
                .collect(Collectors.toList());

        int total = filtered.size();
        int pageNumber = pageable.getPageNumber();
        int pageSize = pageable.getPageSize();

        int fromIndex = Math.max(pageNumber * pageSize, 0);
        int toIndex = Math.min(fromIndex + pageSize, total);

        List<AnnouncementResponse> content = (fromIndex >= total) 
                ? List.of() 
                : filtered.subList(fromIndex, toIndex).stream()
                          .map(AnnouncementResponse::forAdmin)
                          .collect(Collectors.toList());

        return new PageImpl<>(content, pageable, total);
    }

    /** Newest first: when it went out, else when it is due, else when it was written. */
    private static LocalDateTime listTime(Announcement ann) {
        if (ann.getSentAt() != null) return ann.getSentAt();
        if (ann.getScheduledAt() != null) return ann.getScheduledAt();
        return ann.getCreatedAt() != null ? ann.getCreatedAt() : LocalDateTime.MIN;
    }

    @Override
    @Transactional(readOnly = true)
    public Map<String, Long> countAdminAnnouncements(String search) {
        Map<String, Long> counts = new java.util.LinkedHashMap<>();
        counts.put("all", 0L);
        for (AnnouncementStatus s : AnnouncementStatus.values()) {
            counts.put(s.name(), 0L);
        }
        String term = StringUtils.hasText(search) ? search.trim().toLowerCase() : null;
        for (Announcement ann : announcementRepository.findAll()) {
            if (term != null
                    && (ann.getTitle() == null || !ann.getTitle().toLowerCase().contains(term))
                    && (ann.getMessage() == null || !ann.getMessage().toLowerCase().contains(term))) {
                continue;
            }
            counts.merge("all", 1L, Long::sum);
            counts.merge(ann.getStatus().name(), 1L, Long::sum);
        }
        return counts;
    }

    @Override
    @Transactional
    public AnnouncementResponse setWebsiteAndTv(UUID announcementId, Boolean showOnWebsite, Boolean showOnTv) {
        Announcement announcement = announcementRepository.findById(announcementId)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found with id: " + announcementId));
        announcement.setChannels(announcement.getChannels().with(null, showOnWebsite, showOnTv));
        Announcement saved = announcementRepository.save(announcement);
        log.info("Announcement website/TV changed. id={}, website={}, tv={}", announcementId,
                saved.getChannels().isWebsite(), saved.getChannels().isTv());
        return AnnouncementResponse.forAdmin(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<AnnouncementResponse> getMemberAnnouncements(
            LocalDateTime startDate,
            LocalDateTime endDate,
            Channel channel,
            Pageable pageable) {

        log.debug("Fetching member announcements - startDate={}, endDate={}, page={}", startDate, endDate, pageable.getPageNumber());

        List<Announcement> allAnnouncements = announcementRepository.findAll();

        List<Announcement> filtered = allAnnouncements.stream()
                .filter(ann -> ann.getStatus() == AnnouncementStatus.sent)
                .filter(ann -> ann.getChannels().shownOn(channel))
                .filter(ann -> {
                    if (startDate != null && endDate != null) {
                        return (ann.getScheduledAt() != null) && !ann.getScheduledAt().isBefore(startDate) && !ann.getScheduledAt().isAfter(endDate);
                    }
                    return true;
                })
                // important first, then newest first
                .sorted(Comparator.comparing(Announcement::isImportant).reversed()
                        .thenComparing(Announcement::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());

        int total = filtered.size();
        int pageNumber = pageable.getPageNumber();
        int pageSize = pageable.getPageSize();

        int fromIndex = Math.max(pageNumber * pageSize, 0);
        int toIndex = Math.min(fromIndex + pageSize, total);

        List<AnnouncementResponse> content = (fromIndex >= total)
                ? List.of()
                : filtered.subList(fromIndex, toIndex).stream()
                          .map(AnnouncementResponse::fromEntity)
                          .collect(Collectors.toList());

        return new PageImpl<>(content, pageable, total);
    }

    @Override
    @Transactional(readOnly = true)
    public AnnouncementResponse getAnnouncementById(UUID announcementId) {
        log.debug("Fetching announcement by ID={} ", announcementId);

        Announcement announcement = announcementRepository.findById(announcementId)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found with id: " + announcementId));

        return AnnouncementResponse.fromEntity(announcement);
    }

    @Override
    @Transactional
    public void deleteAnnouncement(UUID announcementId, AdminUser deletedBy) {
        log.debug("Deleting announcement. id={}, deletedBy={}", announcementId, deletedBy.getEmail());
        Announcement announcement = announcementRepository.findById(announcementId)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found with id: " + announcementId));

        if (announcement.getStatus() == AnnouncementStatus.sent) {
            log.warn("Cannot delete sent announcement. id={}", announcementId);
            throw new IllegalArgumentException("Cannot delete announcements that have already been sent.");
        }

        announcementRepository.delete(announcement);
        log.info("Announcement deleted successfully. id={}", announcementId);
    }

    @Override
    @Transactional(readOnly = true)
    public AnnouncementResponse getAdminAnnouncementById(UUID announcementId) {
        Announcement announcement = announcementRepository.findById(announcementId)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found with id: " + announcementId));
        return AnnouncementResponse.forAdmin(announcement);
    }

    @Override
    @Transactional
    public AnnouncementResponse changeAnnouncementStatus(UUID announcementId, String statusRaw, AdminUser updatedBy, String ipAddress, String userAgent) {
        log.debug("Changing announcement status. id={}, newStatus={}, updatedBy={}", announcementId, statusRaw, updatedBy.getEmail());

        Announcement announcement = announcementRepository.findById(announcementId)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found with id: " + announcementId));

        AnnouncementStatus requestedStatus = resolveStatus(statusRaw);
        AnnouncementStatus currentStatus = announcement.getStatus();

        if (currentStatus == AnnouncementStatus.sent && requestedStatus != AnnouncementStatus.sent) {
            throw new IllegalArgumentException("Cannot change announcement status from 'sent'");
        }

        announcement.setStatus(requestedStatus);
        validate(announcement);
        Announcement saved = announcementRepository.save(announcement);

        log.info("Announcement status changed successfully. id={}, status={}", announcementId, saved.getStatus());

        // Auto-send push notification when status transitions to sent
        if (requestedStatus == AnnouncementStatus.sent && currentStatus != AnnouncementStatus.sent) {
            markSent(saved, updatedBy != null ? updatedBy.getFullName() : null);
        }

        return AnnouncementResponse.forAdmin(saved);
    }

    /**
     * Send a push notification for a sent announcement to all registered devices.
     * - Can only notify announcements with status = sent.
     * - Reuses the existing private sendAnnouncementNotification helper.
     * - Returns 1 (topic-based send always targets all subscribed devices at once).
     */
    @Override
    @Transactional
    public int notifyAnnouncement(UUID announcementId) {
        log.debug("Sending push notification for announcement. id={}", announcementId);

        Announcement announcement = announcementRepository.findById(announcementId)
                .orElseThrow(() -> new ResourceNotFoundException("Announcement not found with id: " + announcementId));

        if (announcement.getStatus() != AnnouncementStatus.sent) {
            throw new IllegalArgumentException(
                    "Only sent announcements can be notified. Current status: " + announcement.getStatus());
        }

        push(announcement);

        log.info("Announcement notification sent via topic. id={}", announcementId);
        return 1;
    }

    @Override
    @Transactional
    public int sendDueScheduledAnnouncements(LocalDateTime now) {
        List<Announcement> due = announcementRepository
                .findByStatusAndScheduledAtLessThanEqual(AnnouncementStatus.scheduled, now);
        for (Announcement announcement : due) {
            // The admin who scheduled it is the sender.
            markSent(announcement, announcement.getCreatedBy() != null ? announcement.getCreatedBy().getFullName() : null);
            Announcement saved = announcement;
            log.info("Scheduled announcement sent. id={}, scheduledAt={}", saved.getId(), saved.getScheduledAt());
        }
        return due.size();
    }

    /**
     * Marks it sent now, by the given admin, and pushes it when it shows in the app.
     * Important ones get a warning sign in the push title.
     */
    private void markSent(Announcement announcement, String sentByName) {
        announcement.setStatus(AnnouncementStatus.sent);
        announcement.setSentAt(LocalDateTime.now(currentMasjid.zone()));
        announcement.setSentByName(sentByName);
        if (announcement.getChannels().isApp()) {
            push(announcement);
        }
        announcementRepository.save(announcement);
    }

    /** One push to the masjid's announcements topic; failures are logged, not thrown. */
    private void push(Announcement announcement) {
        try {
            Map<String, String> data = Map.of(
                    "type", "announcement",
                    "id", announcement.getId().toString()
            );
            String title = announcement.isImportant() ? "⚠️ " + announcement.getTitle() : announcement.getTitle();
            fcmService.sendToTopic(PushTopic.ANNOUNCEMENTS.forCurrentMasjid(), title, announcement.getMessage(), data);

            announcement.setNotificationSent(true);
            announcement.setNotificationSentAt(LocalDateTime.now());
            announcement.setRecipientCount((int) deviceRepository.count());
            announcementRepository.save(announcement);

            log.info("Announcement notification sent via topic. id={}", announcement.getId());
        } catch (Exception e) {
            log.error("Failed to send announcement notification. id={}, error={}", announcement.getId(), e.getMessage(), e);
        }
    }

    /** The rules every saved announcement follows. */
    private void validate(Announcement a) {
        if (!StringUtils.hasText(a.getTitle())) {
            throw new IllegalArgumentException("Title is required");
        }
        if (a.getTitle().length() > MAX_TITLE) {
            throw new IllegalArgumentException("Title must be at most " + MAX_TITLE + " characters");
        }
        if (!StringUtils.hasText(a.getMessage())) {
            throw new IllegalArgumentException("Message is required");
        }
        if (a.getMessage().length() > MAX_MESSAGE) {
            throw new IllegalArgumentException("Message must be at most " + MAX_MESSAGE + " characters");
        }
        ChannelFlags c = a.getChannels();
        if (!c.isApp() && !c.isWebsite() && !c.isTv()) {
            throw new IllegalArgumentException("Choose at least one place to show it: app, website or TV");
        }
        if (a.getStatus() == AnnouncementStatus.scheduled) {
            if (a.getScheduledAt() == null) {
                throw new IllegalArgumentException("Choose when to send it");
            }
            if (!a.getScheduledAt().isAfter(LocalDateTime.now(currentMasjid.zone()))) {
                throw new IllegalArgumentException("The send time has passed. Pick a later time or send it now");
            }
        }
    }

    /** Trimmed http(s) link, or null for none. */
    private static String cleanLink(String raw) {
        if (!StringUtils.hasText(raw)) {
            return null;
        }
        String link = raw.trim();
        if (!link.matches("(?i)^https?://\\S+$")) {
            throw new IllegalArgumentException("The link must start with http:// or https://");
        }
        if (link.length() > 500) {
            throw new IllegalArgumentException("The link must be at most 500 characters");
        }
        return link;
    }


    private LocalDateTime parseDate(String date) {
        if (!StringUtils.hasText(date)) {
            return null;
        }
        try {
            return LocalDateTime.parse(date, DateTimeFormatter.ISO_DATE_TIME);
        } catch (DateTimeParseException ex) {
            log.error("Invalid date format for announcement. value={}", date);
            throw new IllegalArgumentException("Invalid date format. Expected ISO-8601, e.g. 2025-02-15T18:00:00");
        }
    }

    private AnnouncementStatus resolveStatus(String status) {
        if (!StringUtils.hasText(status)) {
            return AnnouncementStatus.draft;
        }
        try {
            return AnnouncementStatus.valueOf(status.trim().toLowerCase());
        } catch (IllegalArgumentException ex) {
            log.error("Invalid announcement status provided. value={}", status);
            throw new IllegalArgumentException("Invalid status. Allowed values: draft, scheduled, sent");
        }
    }
}

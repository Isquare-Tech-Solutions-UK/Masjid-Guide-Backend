package com.masjidapp.events;

import com.masjidapp.entity.Event;
import com.masjidapp.entity.EventStatus;
import com.masjidapp.push.PushTopic;
import com.masjidapp.repository.EventRepository;
import com.masjidapp.service.FcmService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reminds members of an event about 12 hours before it starts: one push per
 * event on the masjid's events topic. Events shown only on the website or TV
 * are not pushed, and an event whose notification went out in the last 12
 * hours is marked reminded without another push.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class EventReminderService {

    public static final Duration LEAD = Duration.ofHours(12);

    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("h:mm a", Locale.UK);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK);

    private final EventRepository eventRepository;
    private final FcmService fcmService;
    private final com.masjidapp.adminnotifications.AdminNotificationService adminNotifications;

    /** Sends the reminders due at {@code now} (the masjid's local time). Returns how many were pushed. */
    @Transactional
    public int sendDue(LocalDateTime now) {
        List<Event> due = eventRepository.findByStatusAndReminderSentAtIsNullAndDateAfterAndDateLessThanEqual(
                EventStatus.published, now, now.plus(LEAD));
        int sent = 0;
        for (Event event : due) {
            event.setReminderSentAt(now);
            boolean justNotified = event.getNotificationSentAt() != null
                    && event.getNotificationSentAt().isAfter(now.minus(LEAD));
            if (event.getChannels().isApp() && !justNotified) {
                try {
                    fcmService.sendToTopic(PushTopic.EVENTS.forCurrentMasjid(), event.getTitle(), body(event, now),
                            data(event));
                    sent++;
                    adminNotifications.record(com.masjidapp.adminnotifications.AdminNotificationService.REMINDER_SENT,
                            "Reminder sent for " + event.getTitle(),
                            "Members with event alerts on were reminded: " + body(event, now) + ".", event.getId());
                } catch (RuntimeException e) {
                    // Marked anyway: a retry every few minutes would spam if FCM half-works.
                    log.error("Event reminder failed. eventId={}, error={}", event.getId(), e.getMessage(), e);
                }
            }
        }
        eventRepository.saveAll(due);
        return sent;
    }

    static String body(Event event, LocalDateTime now) {
        LocalDateTime start = event.getDate();
        String day = start.toLocalDate().equals(now.toLocalDate()) ? "Today"
                : start.toLocalDate().equals(now.toLocalDate().plusDays(1)) ? "Tomorrow"
                : DAY.format(start);
        String time = TIME.format(start).toLowerCase(Locale.UK);
        String venue = event.getVenue() == null || event.getVenue().isBlank() ? "" : " · " + event.getVenue();
        return day + " at " + time + venue;
    }

    private static Map<String, String> data(Event event) {
        Map<String, String> data = new HashMap<>();
        data.put("type", "event_reminder");
        data.put("id", event.getId().toString());
        return data;
    }
}

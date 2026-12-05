package com.masjidapp.adminnotifications;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** The notifications panel: newest first, with how many are unread. */
public record AdminNotificationsView(List<Item> items, int unread) {

    /**
     * @param kind   donation_failed, campaign_milestone, reminder_sent or prayer_times_missing
     * @param refId  the campaign, donation or event it is about
     * @param action what the panel's button does, e.g. upload_prayer_times; null for none
     */
    public record Item(UUID id, String kind, String title, String body, UUID refId, LocalDateTime createdAt,
                       boolean unread, String action) {
    }
}

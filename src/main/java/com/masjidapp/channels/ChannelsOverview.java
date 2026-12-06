package com.masjidapp.channels;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/** Everything the App, website & TV hub shows, from real data. */
public record ChannelsOverview(App app, Website website, Tv tv) {

    /**
     * @param status   not_started, in_review or live
     * @param installs app installs that registered for notifications
     * @param shareLink one link that opens the right store for the phone (QR code and message)
     */
    public record App(String name, String brandColour, String status, long installs,
                      String appStoreUrl, String playStoreUrl, String shareMessage, String shareLink) {
    }

    /**
     * @param publishedAt when it was last switched on (kept after it is switched off)
     */
    public record Website(boolean enabled, String address, String look, WebsiteSections sections,
                          Instant publishedAt, String publishedBy) {
    }

    public record Tv(String theme, List<Screen> screens) {
    }

    public record Screen(UUID id, String name, String layout, LocalDateTime pairedAt, LocalDateTime lastSeenAt, boolean online) {
    }
}

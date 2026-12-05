package com.masjidapp.push;

import com.masjidapp.tenant.TenantContext;

import java.util.UUID;

/**
 * The push topics of a masjid. Every topic name starts with {@code m-{masjidId}-},
 * so a send for one masjid never reaches the apps of another.
 */
public enum PushTopic {
    ANNOUNCEMENTS("announcements"),
    EVENTS("events"),
    PRAYER_UPDATES("prayer-updates");

    private final String suffix;

    PushTopic(String suffix) {
        this.suffix = suffix;
    }

    /** The topic name for this masjid, e.g. {@code m-3f2a...-announcements}. */
    public String forMasjid(UUID masjidId) {
        return "m-" + masjidId + "-" + suffix;
    }

    /** The topic name for the masjid of the current request or job. */
    public String forCurrentMasjid() {
        return forMasjid(TenantContext.requireMasjidId());
    }
}

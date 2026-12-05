package com.masjidapp.channels;

import com.masjidapp.entity.MasjidSettings;
import jakarta.validation.constraints.NotNull;

/** The parts of the masjid website that show. */
public record WebsiteSections(
        @NotNull Boolean prayerTimes,
        @NotNull Boolean events,
        @NotNull Boolean announcements,
        @NotNull Boolean donate,
        @NotNull Boolean about) {

    static WebsiteSections of(MasjidSettings s) {
        return new WebsiteSections(s.isWebsiteShowPrayer(), s.isWebsiteShowEvents(), s.isWebsiteShowAnnouncements(),
                s.isWebsiteShowDonate(), s.isWebsiteShowAbout());
    }

    void applyTo(MasjidSettings s) {
        s.setWebsiteShowPrayer(prayerTimes);
        s.setWebsiteShowEvents(events);
        s.setWebsiteShowAnnouncements(announcements);
        s.setWebsiteShowDonate(donate);
        s.setWebsiteShowAbout(about);
    }
}

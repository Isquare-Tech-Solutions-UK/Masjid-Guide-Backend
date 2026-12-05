-- Website management (Admin 2.0): which parts of the masjid website show.
ALTER TABLE masjid_settings
    ADD COLUMN website_show_prayer        boolean NOT NULL DEFAULT true,
    ADD COLUMN website_show_events        boolean NOT NULL DEFAULT true,
    ADD COLUMN website_show_announcements boolean NOT NULL DEFAULT true,
    ADD COLUMN website_show_donate        boolean NOT NULL DEFAULT true,
    ADD COLUMN website_show_about         boolean NOT NULL DEFAULT true;

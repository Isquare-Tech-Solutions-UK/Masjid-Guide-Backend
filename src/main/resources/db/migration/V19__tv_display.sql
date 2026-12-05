-- Masjid TV (Admin 2.0, 09.16–09.23): what the screens show beside the prayer
-- times, and an emergency message that covers every screen until it ends.
ALTER TABLE masjid_settings
    ADD COLUMN tv_show_announcements boolean NOT NULL DEFAULT true,
    ADD COLUMN tv_show_events        boolean NOT NULL DEFAULT true,
    ADD COLUMN tv_show_campaign      boolean NOT NULL DEFAULT true,
    ADD COLUMN tv_jumuah_mode        boolean NOT NULL DEFAULT true,
    ADD COLUMN emergency_message     varchar(120),
    ADD COLUMN emergency_started_at  timestamp without time zone,
    ADD COLUMN emergency_until       timestamp without time zone,
    ADD COLUMN emergency_started_by  varchar(150);

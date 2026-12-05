-- MG-186: an admin picks where each event and announcement shows (the app,
-- the masjid website, the TV), and marks announcements as important.
-- Everything shows everywhere unless the admin says otherwise.

ALTER TABLE events
    ADD COLUMN show_on_app     boolean NOT NULL DEFAULT true,
    ADD COLUMN show_on_website boolean NOT NULL DEFAULT true,
    ADD COLUMN show_on_tv      boolean NOT NULL DEFAULT true;

ALTER TABLE announcements
    ADD COLUMN show_on_app     boolean NOT NULL DEFAULT true,
    ADD COLUMN show_on_website boolean NOT NULL DEFAULT true,
    ADD COLUMN show_on_tv      boolean NOT NULL DEFAULT true,
    ADD COLUMN is_important    boolean NOT NULL DEFAULT false;

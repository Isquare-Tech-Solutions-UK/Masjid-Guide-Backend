-- App, website & TV (Admin 2.0).
-- The app's name and colour, its store links and share message; whether the
-- website is on and its look; the TV colour theme.
ALTER TABLE masjid_settings
    ADD COLUMN app_name             varchar(30),
    ADD COLUMN brand_colour         varchar(7)  NOT NULL DEFAULT '#077734',
    ADD COLUMN app_status           varchar(20) NOT NULL DEFAULT 'not_started',
    ADD COLUMN app_store_url        varchar(300),
    ADD COLUMN play_store_url       varchar(300),
    ADD COLUMN share_message        varchar(500),
    ADD COLUMN website_enabled      boolean     NOT NULL DEFAULT false,
    ADD COLUMN website_look         varchar(30) NOT NULL DEFAULT 'classic',
    ADD COLUMN website_published_at timestamp without time zone,
    ADD COLUMN website_published_by varchar(150),
    ADD COLUMN tv_theme             varchar(30) NOT NULL DEFAULT 'emerald';

-- A paired TV stays on the masjid's list as a screen. It identifies itself
-- with the token it polled with while pairing (only a SHA-256 is stored).
CREATE TABLE tv_screens (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id    uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    name         varchar(60) NOT NULL,
    token_hash   varchar(64) NOT NULL UNIQUE,
    paired_by    uuid REFERENCES admin_users (id) ON DELETE SET NULL,
    paired_at    timestamp without time zone NOT NULL DEFAULT now(),
    last_seen_at timestamp without time zone
);

CREATE INDEX idx_tv_screens_masjid ON tv_screens (masjid_id);

ALTER TABLE tv_screens ENABLE ROW LEVEL SECURITY;
ALTER TABLE tv_screens FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON tv_screens
    USING (
        masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
        OR current_setting('app.rls_bypass', true) = 'on'
    )
    WITH CHECK (
        masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
        OR current_setting('app.rls_bypass', true) = 'on'
    );

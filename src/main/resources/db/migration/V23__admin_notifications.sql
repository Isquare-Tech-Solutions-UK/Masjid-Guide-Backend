-- MG-184 11.01: the admin console's notifications panel. Things that happened
-- at the masjid that an admin may want to act on (a failed donation, a
-- campaign milestone, a reminder sent). Kept for 30 days. Read state is per
-- admin per masjid: everything newer than notifications_read_at is unread.

CREATE TABLE admin_notifications (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id   uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    kind        varchar(40) NOT NULL,
    title       varchar(200) NOT NULL,
    body        varchar(500),
    ref_id      uuid,
    created_at  timestamp without time zone NOT NULL DEFAULT now()
);

CREATE INDEX idx_admin_notifications_masjid ON admin_notifications (masjid_id, created_at DESC);

ALTER TABLE admin_notifications ENABLE ROW LEVEL SECURITY;
ALTER TABLE admin_notifications FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON admin_notifications
    USING (
        masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
        OR current_setting('app.rls_bypass', true) = 'on'
    )
    WITH CHECK (
        masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
        OR current_setting('app.rls_bypass', true) = 'on'
    );

ALTER TABLE admin_masjid_memberships ADD COLUMN notifications_read_at timestamp without time zone;

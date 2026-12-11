-- One row per masjid: bumped after every committed save of something the
-- website, TV or app shows (ContentChanges). TVs read the version on their
-- 10-second check-in and reload when it changes.
CREATE TABLE masjid_content_changes (
    masjid_id  uuid PRIMARY KEY REFERENCES masjids (id) ON DELETE CASCADE,
    version    bigint                   NOT NULL DEFAULT 1,
    changed_at timestamp with time zone NOT NULL DEFAULT now()
);

ALTER TABLE masjid_content_changes ENABLE ROW LEVEL SECURITY;
ALTER TABLE masjid_content_changes FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON masjid_content_changes
    USING (
        masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
        OR current_setting('app.rls_bypass', true) = 'on'
    )
    WITH CHECK (
        masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
        OR current_setting('app.rls_bypass', true) = 'on'
    );

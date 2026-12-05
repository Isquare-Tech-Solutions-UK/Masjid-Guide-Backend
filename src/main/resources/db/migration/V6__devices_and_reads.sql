-- MG-180: each app install registers its push token with its masjid, and
-- reports when it opens an announcement so admins see how many read it.
-- installation_id is a random id the app keeps for as long as it is installed.

CREATE TABLE devices (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id       uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    installation_id varchar(64) NOT NULL,
    fcm_token       text NOT NULL,
    platform        varchar(16) NOT NULL,
    app_version     varchar(32),
    created_at      timestamp without time zone DEFAULT now(),
    last_seen_at    timestamp without time zone DEFAULT now(),
    UNIQUE (masjid_id, installation_id)
);

CREATE TABLE announcement_reads (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id       uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    announcement_id uuid NOT NULL REFERENCES announcements (id) ON DELETE CASCADE,
    installation_id varchar(64) NOT NULL,
    opened_at       timestamp without time zone DEFAULT now(),
    UNIQUE (announcement_id, installation_id)
);

CREATE INDEX idx_announcement_reads_masjid ON announcement_reads (masjid_id);

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY['devices', 'announcement_reads']
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format($p$
            CREATE POLICY tenant_isolation ON %I
                USING (
                    masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
                    OR current_setting('app.rls_bypass', true) = 'on'
                )
                WITH CHECK (
                    masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
                    OR current_setting('app.rls_bypass', true) = 'on'
                )
        $p$, t);
    END LOOP;
END;
$$;

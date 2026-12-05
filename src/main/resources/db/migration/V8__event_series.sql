-- MG-186: repeating events. A series holds the repeat rule; each occurrence is
-- an ordinary events row pointing at it, so every list, channel, notification
-- and the TV treat occurrences like any other event. Occurrences are made up
-- to generated_until (about six months ahead); a daily job makes more.

CREATE TABLE event_series (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id       uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    frequency       varchar(10) NOT NULL CHECK (frequency IN ('DAILY', 'WEEKLY', 'MONTHLY')),
    interval_count  integer NOT NULL DEFAULT 1 CHECK (interval_count BETWEEN 1 AND 12),
    days_of_week    varchar(30),
    monthly_by      varchar(15) CHECK (monthly_by IN ('DAY_OF_MONTH', 'WEEKDAY')),
    starts_on       date NOT NULL,
    until_date      date,
    max_count       integer CHECK (max_count BETWEEN 2 AND 200),
    generated_until date NOT NULL,
    created_at      timestamp without time zone DEFAULT now(),
    updated_at      timestamp without time zone DEFAULT now()
);

CREATE INDEX idx_event_series_masjid ON event_series (masjid_id);

ALTER TABLE events ADD COLUMN series_id uuid REFERENCES event_series (id) ON DELETE SET NULL;
CREATE INDEX idx_events_series ON events (series_id, date) WHERE series_id IS NOT NULL;

ALTER TABLE event_series ENABLE ROW LEVEL SECURITY;
ALTER TABLE event_series FORCE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON event_series
    USING (
        masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
        OR current_setting('app.rls_bypass', true) = 'on'
    )
    WITH CHECK (
        masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
        OR current_setting('app.rls_bypass', true) = 'on'
    );

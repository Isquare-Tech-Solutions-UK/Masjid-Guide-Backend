-- MG-186: members get one reminder push about 12 hours before an event.
ALTER TABLE events ADD COLUMN reminder_sent_at timestamp without time zone;
CREATE INDEX idx_events_reminder_due ON events (masjid_id, date)
    WHERE reminder_sent_at IS NULL AND status = 'published' AND is_deleted = false;

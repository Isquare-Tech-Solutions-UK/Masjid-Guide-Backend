-- MG-184: the admin announcements screens.
-- link: optional "Read more" link shown with the announcement.
-- sent_at / sent_by_name: when it went out and who sent it ("Sent Fri 18:00 by Imran"),
--   kept as text so it survives the admin leaving.
-- recipient_count: phones with the app when the push went out ("Sent to 1,248 people").
ALTER TABLE announcements
    ADD COLUMN link varchar(500),
    ADD COLUMN sent_at timestamp,
    ADD COLUMN sent_by_name varchar(100),
    ADD COLUMN recipient_count integer;

UPDATE announcements
   SET sent_at = COALESCE(notification_sent_at, scheduled_at, created_at)
 WHERE status = 'sent';

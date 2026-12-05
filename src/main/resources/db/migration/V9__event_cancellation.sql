-- MG-186: cancelling an event keeps it, marked cancelled with when and why,
-- so members who saw it can be told.
ALTER TABLE events ADD COLUMN cancelled_at timestamp without time zone;
ALTER TABLE events ADD COLUMN cancel_reason varchar(500);

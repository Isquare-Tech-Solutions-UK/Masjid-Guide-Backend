-- MG-184: events get a type ("Talk", "Class", ...) from the masjid's own list,
-- and remember who cancelled them ("Cancelled by Imran K.").
ALTER TABLE masjids ADD COLUMN event_types jsonb;
ALTER TABLE events ADD COLUMN event_type varchar(20);
ALTER TABLE events ADD COLUMN cancelled_by_name varchar(100);

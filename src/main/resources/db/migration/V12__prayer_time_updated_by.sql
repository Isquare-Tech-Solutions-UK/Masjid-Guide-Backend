-- MG-184: the timetable shows who last changed a day ("Last updated by Imran Khan · 3 Oct, 10:12").
-- The name is kept as it was at the time, so it survives the admin leaving.
ALTER TABLE prayer_times ADD COLUMN updated_by_name varchar(100);

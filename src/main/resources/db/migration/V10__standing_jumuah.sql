-- MG-186: a masjid's standing Jumu'ah times, used for any Friday whose
-- timetable row has none. Same shape as prayer_times.jumuah_times:
-- [{"khutbah":"13:00","jamah":"13:30","label":"English"}, ...]
ALTER TABLE masjids ADD COLUMN jumuah_times jsonb;

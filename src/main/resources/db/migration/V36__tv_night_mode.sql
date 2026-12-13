-- Existing TVs already dim overnight, independently of the old Friday option.
ALTER TABLE masjid_settings ADD COLUMN tv_night_mode boolean NOT NULL DEFAULT true;

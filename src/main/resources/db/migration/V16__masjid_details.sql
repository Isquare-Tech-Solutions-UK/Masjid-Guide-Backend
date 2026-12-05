-- My Masjid details (Admin 2.0): the organisation that runs the masjid.
-- Extra services and facilities live in the existing jsonb columns.
ALTER TABLE masjid_settings ADD COLUMN organisation varchar(150);

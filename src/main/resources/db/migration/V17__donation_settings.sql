-- Donations & bank (Admin 2.0): masjid-wide donation options, and who last changed the Stripe keys.
ALTER TABLE masjid_settings
    ADD COLUMN donations_cover_fee      boolean NOT NULL DEFAULT true,
    ADD COLUMN donations_anonymous      boolean NOT NULL DEFAULT true,
    ADD COLUMN donations_recent_donors  boolean NOT NULL DEFAULT true,
    ADD COLUMN stripe_keys_updated_by   varchar(150);

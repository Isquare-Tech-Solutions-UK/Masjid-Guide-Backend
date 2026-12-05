-- MG-182: admins sign in on one shared console (console.masjidguide.com), so
-- a refresh token remembers which masjid its session is for.
-- Tokens from before this migration have none and must sign in again.
ALTER TABLE refresh_tokens
    ADD COLUMN masjid_id uuid REFERENCES masjids (id) ON DELETE CASCADE;

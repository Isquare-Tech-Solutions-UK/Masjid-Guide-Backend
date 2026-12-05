-- My account (Admin 2.0): an optional mobile, an email change that waits for
-- the new address to be confirmed, and who invited an admin to a masjid.
ALTER TABLE admin_users
    ADD COLUMN mobile                   varchar(30),
    ADD COLUMN pending_email            varchar(255),
    ADD COLUMN pending_email_token_hash varchar(64),
    ADD COLUMN pending_email_expires_at timestamp without time zone;

ALTER TABLE admin_masjid_memberships
    ADD COLUMN invited_by uuid REFERENCES admin_users (id) ON DELETE SET NULL;

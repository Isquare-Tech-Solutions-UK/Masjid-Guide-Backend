-- MG-223 (B13, B14): owner and admin roles per masjid, and Stripe Connect.

-- B14. An admin's role at one masjid. Owners alone change Stripe and bank
-- details and manage the masjid's admins; every masjid keeps at least one.
ALTER TABLE admin_masjid_memberships
    ADD COLUMN role varchar(10) NOT NULL DEFAULT 'admin'
        CHECK (role IN ('owner', 'admin'));

-- Existing masjids: the first admin (the one our team set up) becomes the owner.
UPDATE admin_masjid_memberships m
   SET role = 'owner'
 WHERE m.id = (SELECT f.id
                 FROM admin_masjid_memberships f
                WHERE f.masjid_id = m.masjid_id
             ORDER BY (f.invited_by IS NOT NULL), f.created_at, f.id
                LIMIT 1);

-- B13. The masjid's own Stripe account, connected to the platform with
-- Stripe Connect (Standard account, OAuth). Only its id is kept: no keys.
ALTER TABLE masjid_settings
    ADD COLUMN stripe_account_id varchar(64),
    ADD COLUMN stripe_account_name varchar(150),
    ADD COLUMN stripe_charges_enabled boolean NOT NULL DEFAULT false,
    -- SHA-256 of the one-time state sent through Stripe's sign-in, and when it stops working.
    ADD COLUMN stripe_oauth_state_hash varchar(64),
    ADD COLUMN stripe_oauth_state_expires_at timestamp with time zone;

CREATE UNIQUE INDEX idx_masjid_settings_stripe_account
    ON masjid_settings (stripe_account_id) WHERE stripe_account_id IS NOT NULL;

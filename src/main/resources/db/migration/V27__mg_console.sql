-- MG Console (MG-215): what our team's console shows and changes.

-- Masjids: products on the plan, who set the plan, why it was paused, soft removal.
ALTER TABLE masjids
    ADD COLUMN product_app     boolean      NOT NULL DEFAULT false,
    ADD COLUMN product_pages   boolean      NOT NULL DEFAULT true,
    ADD COLUMN product_screens boolean      NOT NULL DEFAULT false,
    ADD COLUMN plan_since      timestamp without time zone,
    ADD COLUMN plan_set_by     varchar(100),
    ADD COLUMN onboarded_by    varchar(100),
    ADD COLUMN paused_at       timestamp without time zone,
    ADD COLUMN paused_by       varchar(100),
    ADD COLUMN paused_reason   varchar(200),
    ADD COLUMN removed_at      timestamp without time zone,
    ADD COLUMN removed_by      varchar(100);

ALTER TABLE masjids DROP CONSTRAINT IF EXISTS masjids_status_check;
ALTER TABLE masjids ADD CONSTRAINT masjids_status_check CHECK (status IN ('active', 'suspended', 'removed'));

UPDATE masjids SET plan_since = created_at WHERE plan_since IS NULL;

ALTER TABLE masjid_settings ADD COLUMN charity_number varchar(40);

-- Admins: role at the masjid, temporary passwords from the console, first sign-in.
-- Staff: which team they are in.
ALTER TABLE admin_users
    ADD COLUMN role_title               varchar(60),
    ADD COLUMN must_change_password     boolean NOT NULL DEFAULT false,
    ADD COLUMN temp_password_expires_at timestamp without time zone,
    ADD COLUMN password_set_at          timestamp without time zone,
    ADD COLUMN first_login_at           timestamp without time zone,
    ADD COLUMN staff_team               varchar(60);

-- Admins who already signed in count as having signed in for the first time then.
UPDATE admin_users SET first_login_at = last_login_at WHERE first_login_at IS NULL AND last_login_at IS NOT NULL;

-- Call requests: what our team did with each booking.
ALTER TABLE demo_bookings
    ADD COLUMN status     varchar(20) NOT NULL DEFAULT 'to_call'
        CHECK (status IN ('to_call', 'onboarded', 'not_a_fit')),
    ADD COLUMN handled_by varchar(100),
    ADD COLUMN handled_at timestamp with time zone,
    ADD COLUMN reason     varchar(120),
    ADD COLUMN masjid_id  uuid REFERENCES masjids (id) ON DELETE SET NULL;

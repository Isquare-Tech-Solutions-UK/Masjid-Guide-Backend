-- MG Dashboard 13 · Admin onboarding: the one-time set-up an admin sees on
-- their first sign-in after our team creates the masjid in the MG Console.
-- NULL status: never offered (every admin that existed before this).
ALTER TABLE admin_users
    ADD COLUMN onboarding_status          varchar(10),
    ADD COLUMN onboarding_step            integer  NOT NULL DEFAULT 0,
    ADD COLUMN onboarding_donations_later boolean  NOT NULL DEFAULT false;

ALTER TABLE admin_users
    ADD CONSTRAINT admin_users_onboarding_status_check
        CHECK (onboarding_status IS NULL OR onboarding_status IN ('pending', 'done', 'skipped'));

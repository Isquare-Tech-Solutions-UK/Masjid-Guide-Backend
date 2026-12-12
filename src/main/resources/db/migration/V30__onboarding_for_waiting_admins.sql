-- MG-217 follow-up: masjids the MG Console created before V29 whose admin
-- has not yet chosen their own password still get the first-sign-in
-- onboarding, like a masjid created today.
UPDATE admin_users
   SET onboarding_status = 'pending'
 WHERE onboarding_status IS NULL
   AND must_change_password = true;

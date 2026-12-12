-- MG-218 (B5, B11): masjids.product_* are the one record of which products a
-- masjid has; the MG Console and the admin dashboard both read them. Turn a
-- product on where it is already in use (a screen paired, the website on, the
-- app live), and take the Application off Free-plan masjids where it isn't live
-- (Free doesn't include the app).

SELECT set_config('app.rls_bypass', 'on', true);

UPDATE masjids m SET product_screens = true
WHERE NOT m.product_screens AND EXISTS (SELECT 1 FROM tv_screens t WHERE t.masjid_id = m.id);

UPDATE masjids m SET product_pages = true
WHERE NOT m.product_pages AND EXISTS (SELECT 1 FROM masjid_settings s WHERE s.masjid_id = m.id AND s.website_enabled);

UPDATE masjids m SET product_app = true
WHERE NOT m.product_app AND EXISTS (SELECT 1 FROM masjid_settings s WHERE s.masjid_id = m.id AND s.app_status = 'live');

UPDATE masjids m SET product_app = false
WHERE m.product_app
  AND lower(coalesce(m.plan, 'free')) NOT IN ('starter', 'pro')
  AND NOT EXISTS (SELECT 1 FROM masjid_settings s WHERE s.masjid_id = m.id AND s.app_status = 'live');

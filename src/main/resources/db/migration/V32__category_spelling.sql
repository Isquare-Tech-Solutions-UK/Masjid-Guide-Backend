-- MG-218 (F16): one spelling for the campaign categories, in sentence case,
-- with "Da'wah" spelled that way: "Masjid development", "Education & Da'wah",
-- "Charity & welfare". Renames the masjids' categories and their campaigns.

SELECT set_config('app.rls_bypass', 'on', true);

CREATE TEMP TABLE category_spelling (old_name varchar(255), new_name varchar(255)) ON COMMIT DROP;
INSERT INTO category_spelling VALUES
    ('Masjid Development', 'Masjid development'),
    ('Education & Dawa''h', 'Education & Da''wah'),
    ('Education & Dawah', 'Education & Da''wah'),
    ('Education & Dawa''ah', 'Education & Da''wah'),
    ('Charity & Welfare', 'Charity & welfare');

-- A masjid that already has the new spelling keeps that row and loses the old one.
DELETE FROM app_meta_data a
USING category_spelling c
WHERE a.module_name = 'campaign_module'
  AND a.value = c.old_name
  AND EXISTS (SELECT 1 FROM app_meta_data b
              WHERE b.masjid_id = a.masjid_id AND b.module_name = 'campaign_module' AND b.value = c.new_name);

UPDATE app_meta_data a
SET value = c.new_name, updated_at = CURRENT_TIMESTAMP
FROM category_spelling c
WHERE a.module_name = 'campaign_module' AND a.value = c.old_name;

UPDATE campaigns p
SET category = c.new_name
FROM category_spelling c
WHERE p.category = c.old_name;

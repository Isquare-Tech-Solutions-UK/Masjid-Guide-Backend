-- MG-218 (B1): phones and postcodes are now checked against the UK formats
-- (UkFormats.java). Values saved before that which don't fit are cleared so
-- the masjid is asked for them again, and postcodes that do fit are stored in
-- the one shape the API now saves (upper case, one space: "SW1A 1AA").

-- masjid_settings forces row-level security: let this migration see every masjid.
SELECT set_config('app.rls_bypass', 'on', true);

UPDATE masjid_settings
SET contact = jsonb_set(contact, '{phone}', 'null'::jsonb)
WHERE contact ? 'phone'
  AND jsonb_typeof(contact -> 'phone') = 'string'
  AND btrim(contact ->> 'phone') <> ''
  AND regexp_replace(contact ->> 'phone', '[\s().-]', '', 'g') !~ '^(0|\+44|0044)[1-9][0-9]{8,9}$';

UPDATE masjid_settings
SET address = jsonb_set(address, '{postcode}', 'null'::jsonb)
WHERE address ? 'postcode'
  AND jsonb_typeof(address -> 'postcode') = 'string'
  AND btrim(address ->> 'postcode') <> ''
  AND regexp_replace(upper(btrim(address ->> 'postcode')), '\s+', ' ', 'g')
      !~ '^(GIR ?0AA|[A-Z]{1,2}[0-9][A-Z0-9]? ?[0-9][A-Z]{2})$';

UPDATE masjid_settings
SET address = jsonb_set(address, '{postcode}', to_jsonb(
        regexp_replace(upper(regexp_replace(address ->> 'postcode', '\s+', '', 'g')), '^(.+)(.{3})$', '\1 \2')))
WHERE jsonb_typeof(address -> 'postcode') = 'string'
  AND btrim(address ->> 'postcode') <> '';

UPDATE admin_users
SET mobile = NULL
WHERE mobile IS NOT NULL
  AND btrim(mobile) <> ''
  AND regexp_replace(mobile, '[\s().-]', '', 'g') !~ '^(0|\+44|0044)[1-9][0-9]{8,9}$';

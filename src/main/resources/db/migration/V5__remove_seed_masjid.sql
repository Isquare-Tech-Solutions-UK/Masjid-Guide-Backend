-- 2.0 starts with no masjids: every masjid is created through staff
-- onboarding. V1 seeded "Masjid Abu Bakar" (slug abubakar); remove it from
-- databases that ran V1, but only while nothing has been published for it
-- (no prayer times, events, announcements, campaigns or donations). A
-- database where it is already in use keeps it; staff can remove it there.
--
-- The tables have FORCE ROW LEVEL SECURITY, so the checks below turn the
-- bypass on for this transaction only; without it they would see no rows.

SELECT set_config('app.rls_bypass', 'on', true);

DELETE FROM masjids m
WHERE m.id = '550e8400-e29b-41d4-a716-446655440000'
  AND m.slug = 'abubakar'
  AND NOT EXISTS (SELECT 1 FROM prayer_times  t WHERE t.masjid_id = m.id)
  AND NOT EXISTS (SELECT 1 FROM events        t WHERE t.masjid_id = m.id)
  AND NOT EXISTS (SELECT 1 FROM announcements t WHERE t.masjid_id = m.id)
  AND NOT EXISTS (SELECT 1 FROM campaigns     t WHERE t.masjid_id = m.id)
  AND NOT EXISTS (SELECT 1 FROM donations     t WHERE t.masjid_id = m.id);

SELECT set_config('app.rls_bypass', '', true);

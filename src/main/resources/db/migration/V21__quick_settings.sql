-- Quick settings (Admin 2.0): event types and campaign categories can be
-- switched off without losing them. Off types are not offered in the event
-- form or the filters; off categories are not offered in the campaign form or
-- the Donate filters.
ALTER TABLE masjids ADD COLUMN hidden_event_types jsonb;
ALTER TABLE app_meta_data ADD COLUMN enabled boolean NOT NULL DEFAULT true;

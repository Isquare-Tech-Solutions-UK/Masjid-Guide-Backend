-- MG-188: each screen picks its layout, Classic (with the info panel) or
-- Big times (large prayer tiles for the main hall).
ALTER TABLE tv_screens ADD COLUMN layout varchar(16) NOT NULL DEFAULT 'classic';

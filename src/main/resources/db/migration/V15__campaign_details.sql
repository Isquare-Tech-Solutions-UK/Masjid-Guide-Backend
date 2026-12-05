-- MG-184: the admin donations screens.
-- show_on_*: where the campaign shows (app and website on by default, TV with a QR code off).
-- close_on_goal: stop taking gifts and mark it completed once the goal is reached.
-- suggested_amounts: the amount buttons in the app, comma separated whole pounds.
-- show_recent_donors: show "Aisha K. gave £25" lines in the app (never anonymous donors).
-- thank_you_message: shown on the campaign in the app after it ends.
ALTER TABLE campaigns
    ADD COLUMN show_on_app boolean NOT NULL DEFAULT true,
    ADD COLUMN show_on_website boolean NOT NULL DEFAULT true,
    ADD COLUMN show_on_tv boolean NOT NULL DEFAULT false,
    ADD COLUMN close_on_goal boolean NOT NULL DEFAULT true,
    ADD COLUMN suggested_amounts varchar(100) NOT NULL DEFAULT '25,50,100',
    ADD COLUMN show_recent_donors boolean NOT NULL DEFAULT true,
    ADD COLUMN thank_you_message varchar(500);

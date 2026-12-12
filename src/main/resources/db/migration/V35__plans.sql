-- Plans (MG Console): Free, Starter and Pro. Our team sets each masjid's plan
-- (masjids.plan) and configures what each plan includes here. Feature keys are
-- declared in code (com.masjidapp.plans.PlanFeature): true/false, or a limit
-- where null means unlimited.
CREATE TABLE plans (
    key        varchar(20)  PRIMARY KEY CHECK (key IN ('free', 'starter', 'pro')),
    name       varchar(40)  NOT NULL,
    sort_order int          NOT NULL,
    features   jsonb        NOT NULL,
    updated_at timestamptz  NOT NULL DEFAULT now(),
    updated_by varchar(100)
);

-- What our team changed on a plan, for the Activity page.
CREATE TABLE plan_changes (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    plan_key    varchar(20)  NOT NULL REFERENCES plans (key),
    user_id     uuid REFERENCES admin_users (id),
    summary     varchar(1000) NOT NULL,
    old_values  jsonb,
    new_values  jsonb,
    ip_address  varchar(64),
    user_agent  text,
    created_at  timestamptz  NOT NULL DEFAULT now()
);
CREATE INDEX idx_plan_changes_created ON plan_changes (created_at DESC);

-- Free starts with everything on, so no masjid loses anything when plans start
-- to count; our team switches features off from the Console when ready.
INSERT INTO plans (key, name, sort_order, features) VALUES
('free', 'Free', 1, '{
  "product.app": true, "product.pages": true, "product.screens": true,
  "announcements.per_month": null, "events.per_month": null,
  "push.notifications": true, "posts.scheduling": true,
  "donations.online": true, "donations.in_app": true, "donations.campaign_tools": true,
  "app.any_colour": true,
  "website.themes": null, "website.custom_domain": true,
  "tv.screens": null, "tv.colour_sets": null, "tv.custom_slides": true,
  "ramadan.web_tv": true, "ramadan.app": true, "ramadan.giving_reports": true,
  "storage.gb": null, "support.priority": true, "insights.reports": true
}'),
('starter', 'Starter', 2, '{
  "product.app": true, "product.pages": true, "product.screens": true,
  "announcements.per_month": null, "events.per_month": null,
  "push.notifications": true, "posts.scheduling": true,
  "donations.online": true, "donations.in_app": true, "donations.campaign_tools": false,
  "app.any_colour": false,
  "website.themes": 5, "website.custom_domain": false,
  "tv.screens": 3, "tv.colour_sets": 5, "tv.custom_slides": false,
  "ramadan.web_tv": true, "ramadan.app": true, "ramadan.giving_reports": false,
  "storage.gb": 5, "support.priority": false, "insights.reports": false
}'),
('pro', 'Pro', 3, '{
  "product.app": true, "product.pages": true, "product.screens": true,
  "announcements.per_month": null, "events.per_month": null,
  "push.notifications": true, "posts.scheduling": true,
  "donations.online": true, "donations.in_app": true, "donations.campaign_tools": true,
  "app.any_colour": true,
  "website.themes": null, "website.custom_domain": true,
  "tv.screens": null, "tv.colour_sets": null, "tv.custom_slides": true,
  "ramadan.web_tv": true, "ramadan.app": true, "ramadan.giving_reports": true,
  "storage.gb": 20, "support.priority": true, "insights.reports": true
}');

-- Any plan value we don't know counts as Free from now on.
SELECT set_config('app.rls_bypass', 'on', true);
UPDATE masjids SET plan = 'free' WHERE plan IS NULL OR lower(trim(plan)) NOT IN ('free', 'starter', 'pro');
UPDATE masjids SET plan = lower(trim(plan));

-- The plan decides which products a masjid has: masjids.product_* follow it
-- (this also gives back the app that V33 took off Free masjids).
UPDATE masjids m SET
    product_app     = (p.features ->> 'product.app')::boolean,
    product_pages   = (p.features ->> 'product.pages')::boolean,
    product_screens = (p.features ->> 'product.screens')::boolean
FROM plans p WHERE p.key = m.plan;

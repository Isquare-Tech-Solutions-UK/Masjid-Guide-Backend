-- V1__multi_tenant_baseline.sql
--
-- Release 2.0.0 baseline. Replaces the seventeen 1.0 migrations (V1 to V17),
-- which only ever held test data, with one schema built for many masjids.
--
-- * masjids is the tenant table. Every masjid-owned table carries a NOT NULL
--   masjid_id, and uniques that used to be global are now per masjid.
-- * admin_users stay global (one login, one email); admin_masjid_memberships
--   links an admin to the masjid(s) they manage.
-- * Row-level security is forced on every masjid-owned table as a safety net
--   under the application's own tenant filter. The app sets app.masjid_id on
--   each connection; app.rls_bypass = 'on' is only set for platform-wide work
--   (schedulers iterating masjids, staff tools). Superusers bypass RLS
--   regardless, so the application must connect as a normal role.
--
-- Deploying over a 1.0 database: this changes V1, so Flyway's history no
-- longer matches. Drop and recreate the database (it holds test data only).

-- ---------------------------------------------------------------------------
-- Types and helper functions
-- ---------------------------------------------------------------------------

CREATE TYPE admin_role AS ENUM ('super_admin', 'admin');
CREATE TYPE announcement_status AS ENUM ('draft', 'scheduled', 'sent', 'failed');
CREATE TYPE campaign_status AS ENUM ('draft', 'active', 'paused', 'completed', 'cancelled');
CREATE TYPE donation_status AS ENUM ('pending', 'completed', 'failed', 'refunded');
CREATE TYPE event_status AS ENUM ('draft', 'published', 'cancelled', 'completed');

CREATE FUNCTION update_updated_at_column() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    NEW.updated_at = NOW();
    RETURN NEW;
END;
$$;

CREATE FUNCTION update_campaign_totals() RETURNS trigger
    LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.status = 'completed' AND (OLD.status IS NULL OR OLD.status != 'completed') THEN
        UPDATE campaigns
        SET raised_amount = raised_amount + NEW.amount,
            donor_count = donor_count + 1,
            updated_at = NOW()
        WHERE id = NEW.campaign_id;
    END IF;

    IF NEW.status = 'refunded' AND OLD.status = 'completed' THEN
        UPDATE campaigns
        SET raised_amount = raised_amount - OLD.amount,
            donor_count = donor_count - 1,
            updated_at = NOW()
        WHERE id = NEW.campaign_id;
    END IF;

    RETURN NEW;
END;
$$;

-- ---------------------------------------------------------------------------
-- Tenants
-- ---------------------------------------------------------------------------

CREATE TABLE masjids (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    -- Subdomain: abubakar -> abubakar.masjidguide.com
    slug       varchar(63)  NOT NULL UNIQUE
               CHECK (slug ~ '^[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?$'),
    name       varchar(255) NOT NULL,
    status     varchar(20)  NOT NULL DEFAULT 'active'
               CHECK (status IN ('active', 'suspended')),
    timezone   varchar(64)  NOT NULL DEFAULT 'Europe/London',
    -- Free at launch; kept so paid plans can be added without a migration.
    plan       varchar(20)  NOT NULL DEFAULT 'free',
    created_at timestamp without time zone DEFAULT now(),
    updated_at timestamp without time zone DEFAULT now()
);

CREATE TRIGGER update_masjids_updated_at BEFORE UPDATE ON masjids
    FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();

-- ---------------------------------------------------------------------------
-- Admins (global identity) and their masjids
-- ---------------------------------------------------------------------------

CREATE TABLE admin_users (
    id                    uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    username              varchar(50)  NOT NULL UNIQUE,
    email                 varchar(255) NOT NULL UNIQUE,
    password_hash         varchar(255) NOT NULL,
    full_name             varchar(100) NOT NULL,
    role                  admin_role DEFAULT 'admin',
    is_active             boolean DEFAULT true,
    failed_login_attempts integer DEFAULT 0,
    locked_until          timestamp without time zone,
    last_login_at         timestamp without time zone,
    created_at            timestamp without time zone DEFAULT now(),
    updated_at            timestamp without time zone DEFAULT now()
);

CREATE INDEX idx_admin_users_active ON admin_users (is_active) WHERE is_active = true;

CREATE TRIGGER update_admin_users_updated_at BEFORE UPDATE ON admin_users
    FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();

-- 2.0 ships one admin per masjid, but the link lives in its own table so
-- several admins (and invites) can be added later without a migration.
CREATE TABLE admin_masjid_memberships (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    admin_user_id uuid NOT NULL REFERENCES admin_users (id) ON DELETE CASCADE,
    masjid_id     uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    created_at    timestamp without time zone DEFAULT now(),
    UNIQUE (admin_user_id, masjid_id)
);

CREATE INDEX idx_memberships_masjid ON admin_masjid_memberships (masjid_id);

CREATE TABLE refresh_tokens (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    token         varchar(500) NOT NULL UNIQUE,
    admin_user_id uuid NOT NULL REFERENCES admin_users (id) ON DELETE CASCADE,
    expires_at    timestamp without time zone NOT NULL,
    revoked       boolean DEFAULT false,
    revoked_at    timestamp without time zone,
    created_at    timestamp without time zone DEFAULT now()
);

CREATE INDEX idx_refresh_tokens_admin_user_id ON refresh_tokens (admin_user_id);
CREATE INDEX idx_refresh_tokens_expires_at ON refresh_tokens (expires_at);

-- ---------------------------------------------------------------------------
-- Masjid-owned data
-- ---------------------------------------------------------------------------

-- One row per masjid (was a single row for the whole deployment).
CREATE TABLE masjid_settings (
    id                        uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id                 uuid NOT NULL UNIQUE REFERENCES masjids (id) ON DELETE CASCADE,
    created_at                timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at                timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    name                      varchar(100) NOT NULL,
    about                     text,
    logo_url                  varchar(255),
    logo_key                  varchar(255),
    address                   jsonb DEFAULT '{}'::jsonb,
    contact                   jsonb DEFAULT '{}'::jsonb,
    location                  jsonb DEFAULT '{}'::jsonb,
    capacity                  jsonb DEFAULT '{}'::jsonb,
    services                  jsonb DEFAULT '{}'::jsonb,
    facilities                jsonb DEFAULT '{}'::jsonb,
    payment                   jsonb DEFAULT '{}'::jsonb,
    stripe_publishable_key    varchar(255),
    stripe_secret_key_enc     text,
    stripe_webhook_secret_enc text,
    stripe_key_mode           varchar(10),
    stripe_keys_updated_at    timestamp with time zone
);

CREATE TABLE prayer_times (
    id           uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id    uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    date         date NOT NULL,
    hijri_date   varchar(50),
    prayers      jsonb NOT NULL,
    jumuah_times jsonb,
    created_at   timestamp without time zone DEFAULT now(),
    updated_at   timestamp without time zone DEFAULT now(),
    UNIQUE (masjid_id, date)
);

CREATE INDEX idx_prayer_times_prayers ON prayer_times USING gin (prayers);

CREATE TRIGGER update_prayer_times_updated_at BEFORE UPDATE ON prayer_times
    FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();

CREATE TABLE events (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id            uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    title                varchar(255) NOT NULL,
    speaker              varchar(255) NOT NULL,
    date                 timestamp without time zone NOT NULL,
    end_date             timestamp without time zone,
    link                 varchar(500),
    images               jsonb DEFAULT '[]'::jsonb NOT NULL,
    description          text NOT NULL,
    venue                varchar(255) NOT NULL,
    status               event_status DEFAULT 'draft' NOT NULL,
    notification_sent    boolean DEFAULT false,
    notification_sent_at timestamp without time zone,
    created_by           uuid REFERENCES admin_users (id),
    published_at         timestamp without time zone,
    created_at           timestamp without time zone DEFAULT now(),
    updated_at           timestamp without time zone DEFAULT now(),
    is_deleted           boolean DEFAULT false,
    deleted_at           timestamp without time zone,
    deleted_by           uuid REFERENCES admin_users (id)
);

CREATE INDEX idx_events_masjid_date ON events (masjid_id, date);
CREATE INDEX idx_events_status ON events (status);

CREATE TABLE announcements (
    id                   uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id            uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    title                varchar(255) NOT NULL,
    message              text NOT NULL,
    scheduled_at         timestamp without time zone,
    status               announcement_status DEFAULT 'draft' NOT NULL,
    notification_sent    boolean DEFAULT false,
    notification_sent_at timestamp without time zone,
    created_by           uuid REFERENCES admin_users (id),
    created_at           timestamp without time zone DEFAULT now(),
    updated_at           timestamp without time zone DEFAULT now()
);

CREATE INDEX idx_announcements_masjid ON announcements (masjid_id);
-- The scheduler looks for due announcements across masjids.
CREATE INDEX idx_announcements_due ON announcements (scheduled_at) WHERE status = 'scheduled';

CREATE TABLE campaigns (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id     uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    title         varchar(255) NOT NULL,
    description   text NOT NULL,
    category      varchar(50) NOT NULL,
    status        campaign_status DEFAULT 'draft',
    goal_amount   numeric(10,2) NOT NULL,
    raised_amount numeric(10,2) DEFAULT 0.00,
    donor_count   integer DEFAULT 0,
    start_date    date NOT NULL,
    end_date      date,
    media         jsonb DEFAULT '{}'::jsonb,
    created_by    uuid REFERENCES admin_users (id),
    published_at  timestamp without time zone,
    ended_at      timestamp without time zone,
    created_at    timestamp without time zone DEFAULT now(),
    updated_at    timestamp without time zone DEFAULT now()
);

CREATE INDEX idx_campaigns_masjid_status ON campaigns (masjid_id, status);

CREATE TRIGGER update_campaigns_updated_at BEFORE UPDATE ON campaigns
    FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();

CREATE TABLE donations (
    id                         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id                  uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    campaign_id                uuid NOT NULL REFERENCES campaigns (id),
    donor_name                 varchar(100),
    is_anonymous               boolean DEFAULT false,
    amount                     numeric(10,2) NOT NULL,
    processing_fee             numeric(10,2) DEFAULT 0.00,
    cover_fee                  boolean DEFAULT false,
    total_charged              numeric(10,2) NOT NULL,
    currency                   varchar(3) DEFAULT 'GBP',
    stripe_payment_intent_id   varchar(255),
    stripe_checkout_session_id varchar(255),
    payment_method             varchar(20),
    status                     donation_status DEFAULT 'pending',
    receipt_sent               boolean DEFAULT false,
    receipt_sent_at            timestamp without time zone,
    completed_at               timestamp without time zone,
    created_at                 timestamp without time zone DEFAULT now(),
    updated_at                 timestamp without time zone DEFAULT now(),
    -- Each masjid has its own Stripe account, so ids are only unique per masjid.
    UNIQUE (masjid_id, stripe_payment_intent_id)
);

CREATE INDEX idx_donations_campaign ON donations (campaign_id);
CREATE INDEX idx_donations_masjid_status ON donations (masjid_id, status);

CREATE TRIGGER trigger_update_campaign_totals AFTER INSERT OR UPDATE ON donations
    FOR EACH ROW EXECUTE FUNCTION update_campaign_totals();
CREATE TRIGGER update_donations_updated_at BEFORE UPDATE ON donations
    FOR EACH ROW EXECUTE FUNCTION update_updated_at_column();

CREATE TABLE audit_logs (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id   uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    user_id     uuid REFERENCES admin_users (id),
    action      varchar(50) NOT NULL,
    entity_type varchar(50) NOT NULL,
    entity_id   uuid NOT NULL,
    old_values  jsonb,
    new_values  jsonb,
    ip_address  inet,
    user_agent  text,
    created_at  timestamp without time zone DEFAULT now()
);

CREATE INDEX idx_audit_logs_masjid_created ON audit_logs (masjid_id, created_at DESC);
CREATE INDEX idx_audit_logs_entity ON audit_logs (entity_type, entity_id);

-- Per-masjid lists such as donation causes (module_name = 'campaign_module').
CREATE TABLE app_meta_data (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    masjid_id   uuid NOT NULL REFERENCES masjids (id) ON DELETE CASCADE,
    module_name varchar(100) NOT NULL,
    value       varchar(255) NOT NULL,
    created_at  timestamp with time zone DEFAULT CURRENT_TIMESTAMP,
    updated_at  timestamp with time zone DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_app_meta_data_masjid_module ON app_meta_data (masjid_id, module_name);

-- ---------------------------------------------------------------------------
-- First masjid: Masjid Abu Bakar (NWKMA)
-- ---------------------------------------------------------------------------

INSERT INTO masjids (id, slug, name, timezone)
VALUES ('550e8400-e29b-41d4-a716-446655440000', 'abubakar', 'Masjid Abu Bakar', 'Europe/London');

INSERT INTO masjid_settings (masjid_id, name)
VALUES ('550e8400-e29b-41d4-a716-446655440000', 'NWK Muslim Association');

INSERT INTO app_meta_data (masjid_id, module_name, value) VALUES
    ('550e8400-e29b-41d4-a716-446655440000', 'campaign_module', 'General'),
    ('550e8400-e29b-41d4-a716-446655440000', 'campaign_module', 'Masjid Development'),
    ('550e8400-e29b-41d4-a716-446655440000', 'campaign_module', 'Education & Dawa''h'),
    ('550e8400-e29b-41d4-a716-446655440000', 'campaign_module', 'Charity & Welfare');

-- ---------------------------------------------------------------------------
-- Row-level security
-- ---------------------------------------------------------------------------

DO $$
DECLARE
    t text;
BEGIN
    FOREACH t IN ARRAY ARRAY[
        'masjid_settings', 'prayer_times', 'events', 'announcements',
        'campaigns', 'donations', 'audit_logs', 'app_meta_data'
    ]
    LOOP
        EXECUTE format('ALTER TABLE %I ENABLE ROW LEVEL SECURITY', t);
        EXECUTE format('ALTER TABLE %I FORCE ROW LEVEL SECURITY', t);
        EXECUTE format($p$
            CREATE POLICY tenant_isolation ON %I
                USING (
                    masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
                    OR current_setting('app.rls_bypass', true) = 'on'
                )
                WITH CHECK (
                    masjid_id = NULLIF(current_setting('app.masjid_id', true), '')::uuid
                    OR current_setting('app.rls_bypass', true) = 'on'
                )
        $p$, t);
    END LOOP;
END;
$$;

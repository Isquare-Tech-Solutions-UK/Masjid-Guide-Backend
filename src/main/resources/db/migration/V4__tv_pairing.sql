-- MG-182: a masjid TV finds its masjid by pairing. The TV shows a short code;
-- an admin enters it in the console, which links the TV to their masjid.
-- Global like admin_users: a pairing has no masjid until an admin claims it.
-- Only a SHA-256 of the TV's poll token is stored.
CREATE TABLE tv_pairings (
    id              uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code            varchar(6)  NOT NULL UNIQUE,
    poll_token_hash varchar(64) NOT NULL UNIQUE,
    masjid_id       uuid REFERENCES masjids (id) ON DELETE CASCADE,
    paired_by       uuid REFERENCES admin_users (id) ON DELETE SET NULL,
    expires_at      timestamp without time zone NOT NULL,
    paired_at       timestamp without time zone,
    created_at      timestamp without time zone DEFAULT now()
);

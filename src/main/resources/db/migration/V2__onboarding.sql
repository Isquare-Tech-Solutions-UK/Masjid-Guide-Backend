-- MG-178: platform staff, password reset and invitations.

-- iSquare staff who onboard masjids. Staff sign in on the staff console with
-- no masjid; they never use a masjid's own admin pages with that login.
ALTER TABLE admin_users
    ADD COLUMN is_platform_staff boolean NOT NULL DEFAULT false;

-- One-time links for "forgot password" and for a new admin's first password.
-- Only a SHA-256 of the token is stored. Global like admin_users: an admin
-- identity is not owned by one masjid.
CREATE TABLE password_reset_tokens (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    admin_user_id uuid        NOT NULL REFERENCES admin_users (id) ON DELETE CASCADE,
    token_hash    varchar(64) NOT NULL UNIQUE,
    purpose       varchar(20) NOT NULL CHECK (purpose IN ('reset', 'invite')),
    expires_at    timestamp without time zone NOT NULL,
    used_at       timestamp without time zone,
    created_at    timestamp without time zone DEFAULT now()
);

CREATE INDEX idx_password_reset_tokens_admin ON password_reset_tokens (admin_user_id);

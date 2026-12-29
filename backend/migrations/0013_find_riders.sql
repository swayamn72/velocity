-- A name that only one rider has, so friends can find each other. Always small letters.
ALTER TABLE users ADD COLUMN username text UNIQUE CHECK (username ~ '^[a-z0-9_]{3,20}$');
CREATE INDEX users_username_idx ON users USING gin (username gin_trgm_ops);
CREATE INDEX users_name_idx ON users USING gin (name gin_trgm_ops);

-- Kinds of notifications the rider doesn't want. The kinds are in src/push/settings.rs.
ALTER TABLE users ADD COLUMN muted text[] NOT NULL DEFAULT '{posts}';

-- The host picks a rider. Whoever says yes is in, because the host already chose them.
CREATE TABLE ride_invites (
    ride_id    uuid NOT NULL REFERENCES rides (id) ON DELETE CASCADE,
    user_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status     text NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'declined', 'withdrawn')),
    created_at timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (ride_id, user_id)
);
CREATE INDEX ride_invites_user_idx ON ride_invites (user_id);

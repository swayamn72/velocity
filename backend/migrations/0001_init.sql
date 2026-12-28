-- Velocity: first database setup.
-- Times use timestamptz, so every moment is stored exactly, whatever the time zone.
-- Map points use geography(Point, 4326): longitude and latitude, with distances in metres.

CREATE EXTENSION IF NOT EXISTS postgis;


-- ============ PEOPLE ============

-- One row per rider.
CREATE TABLE users (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    google_id        text UNIQUE,                  -- Google's permanent ID for this account
    email            text,                         -- from Google, never shown to other riders
    name             text,                         -- from Google at first, the rider can change it
    photo_url        text,
    age_confirmed_at timestamptz,                  -- when the rider confirmed they are 18+
    created_at       timestamptz NOT NULL DEFAULT now(),
    deleted_at       timestamptz,                  -- set when the rider deletes their account

    -- An active account must have a way to log in. A deleted one has it wiped.
    CONSTRAINT login_required_if_active CHECK (deleted_at IS NOT NULL OR google_id IS NOT NULL)
);

-- One row per logged-in phone.
CREATE TABLE sessions (
    id                  uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    refresh_token_hash  text NOT NULL UNIQUE,      -- never the real token
    previous_token_hash text,                      -- lets a phone retry if it missed the new token
    platform            text NOT NULL CHECK (platform IN ('android', 'ios')),
    push_token          text,                      -- empty if notifications are off
    created_at          timestamptz NOT NULL DEFAULT now(),
    expires_at          timestamptz NOT NULL       -- moves 60 days ahead on every refresh
);
CREATE INDEX sessions_user_idx ON sessions (user_id);

-- A rider can own several bikes.
CREATE TABLE bikes (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    make       text NOT NULL,                      -- e.g. Royal Enfield
    model      text NOT NULL,                      -- e.g. Himalayan
    engine_cc  integer CHECK (engine_cc > 0),      -- empty for electric bikes
    created_at timestamptz NOT NULL DEFAULT now(),

    UNIQUE (user_id, id)                           -- lets ride_members check who owns the bike
);

-- Up to three per rider: each one takes slot 1, 2 or 3.
CREATE TABLE emergency_contacts (
    id      uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    slot    smallint NOT NULL CHECK (slot BETWEEN 1 AND 3),
    name    text NOT NULL,
    phone   text NOT NULL CHECK (phone ~ '^\+[1-9][0-9]{7,14}$'),

    UNIQUE (user_id, slot)
);


-- ============ RIDES ============

CREATE TABLE rides (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    host_id     uuid NOT NULL REFERENCES users (id),
    title       text NOT NULL,
    start_point geography(Point, 4326) NOT NULL,   -- exact spot, approved riders only
    start_name  text NOT NULL,                     -- exact place name, approved riders only
    start_area  text,                              -- general area, shown to everyone
    end_point   geography(Point, 4326) NOT NULL,
    end_name    text NOT NULL,
    end_area    text,
    starts_at   timestamptz NOT NULL,              -- planned start
    max_riders  integer NOT NULL CHECK (max_riders BETWEEN 2 AND 50),
    visibility  text NOT NULL DEFAULT 'public'
                CHECK (visibility IN ('public', 'invite_only')),
    invite_code text NOT NULL UNIQUE,
    status      text NOT NULL DEFAULT 'scheduled'
                CHECK (status IN ('scheduled', 'live', 'ended', 'cancelled')),
    started_at  timestamptz,                       -- when the host actually started
    ended_at    timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);
-- Fast "rides near me".
CREATE INDEX rides_start_point_idx ON rides USING gist (start_point);
-- Fast "upcoming public rides".
CREATE INDEX rides_upcoming_idx ON rides (starts_at)
    WHERE status = 'scheduled' AND visibility = 'public';
CREATE INDEX rides_host_idx ON rides (host_id);

-- Links riders to rides.
CREATE TABLE ride_members (
    ride_id    uuid NOT NULL REFERENCES rides (id) ON DELETE CASCADE,
    user_id    uuid NOT NULL REFERENCES users (id),
    bike_id    uuid,
    role       text NOT NULL DEFAULT 'rider'
               CHECK (role IN ('host', 'lead', 'sweep', 'rider')),
    status     text NOT NULL DEFAULT 'requested'
               CHECK (status IN ('requested', 'approved', 'declined', 'left', 'removed')),
    distance_m integer CHECK (distance_m >= 0),    -- filled in when the ride ends
    created_at timestamptz NOT NULL DEFAULT now(), -- when they asked to join
    joined_at  timestamptz,                        -- when they were approved

    PRIMARY KEY (ride_id, user_id),                -- a rider can't be in one ride twice
    -- The bike must belong to this rider. If the bike is deleted, only bike_id is cleared.
    FOREIGN KEY (user_id, bike_id) REFERENCES bikes (user_id, id)
        ON DELETE SET NULL (bike_id)
);
CREATE INDEX ride_members_user_idx ON ride_members (user_id);
-- Only one host per ride.
CREATE UNIQUE INDEX ride_members_one_host_idx ON ride_members (ride_id) WHERE role = 'host';

-- Every fuel, stop or help signal.
CREATE TABLE ride_signals (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    ride_id    uuid NOT NULL,
    user_id    uuid NOT NULL,
    type       text NOT NULL CHECK (type IN ('fuel', 'stop', 'help')),
    location   geography(Point, 4326),             -- can be empty, so help works without GPS
    created_at timestamptz NOT NULL DEFAULT now(),

    -- Only someone listed in the ride can send a signal.
    FOREIGN KEY (ride_id, user_id) REFERENCES ride_members (ride_id, user_id) ON DELETE CASCADE,
    -- Privacy rule: only help signals may save a location.
    CONSTRAINT location_only_for_help CHECK (type = 'help' OR location IS NULL)
);
CREATE INDEX ride_signals_ride_idx ON ride_signals (ride_id, created_at);


-- ============ SAFETY ============

CREATE TABLE blocks (
    blocker_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    blocked_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT now(),

    PRIMARY KEY (blocker_id, blocked_id),
    CHECK (blocker_id <> blocked_id)
);
CREATE INDEX blocks_blocked_idx ON blocks (blocked_id);

CREATE TABLE reports (
    id               uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    reporter_id      uuid NOT NULL REFERENCES users (id),
    reported_user_id uuid NOT NULL REFERENCES users (id),
    ride_id          uuid REFERENCES rides (id) ON DELETE SET NULL,
    reason           text NOT NULL,
    status           text NOT NULL DEFAULT 'open'
                     CHECK (status IN ('open', 'reviewed', 'closed')),
    created_at       timestamptz NOT NULL DEFAULT now(),

    CHECK (reporter_id <> reported_user_id)
);
CREATE INDEX reports_open_idx ON reports (created_at) WHERE status = 'open';

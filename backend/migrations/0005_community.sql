-- Who follows whom. Following only makes someone's public rides easier to find.
CREATE TABLE follows (
    follower_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    followed_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    created_at  timestamptz NOT NULL DEFAULT now(),

    PRIMARY KEY (follower_id, followed_id),
    CHECK (follower_id <> followed_id)
);
CREATE INDEX follows_followed_idx ON follows (followed_id);

CREATE TABLE clubs (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id   uuid NOT NULL REFERENCES users (id),
    name       text NOT NULL CHECK (length(name) BETWEEN 1 AND 50),
    about      text CHECK (length(about) BETWEEN 1 AND 1000),
    area       text CHECK (length(area) BETWEEN 1 AND 100),  -- such as "Mumbai"
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX clubs_owner_idx ON clubs (owner_id);
-- Fast search for a part of the name.
CREATE EXTENSION IF NOT EXISTS pg_trgm;
CREATE INDEX clubs_name_idx ON clubs USING gin (name gin_trgm_ops);

-- The owner is a member too. Someone who leaves is deleted from here, but someone the owner
-- removed or declined stays, so they can't ask again.
CREATE TABLE club_members (
    club_id    uuid NOT NULL REFERENCES clubs (id) ON DELETE CASCADE,
    user_id    uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    status     text NOT NULL DEFAULT 'requested'
               CHECK (status IN ('requested', 'approved', 'removed')),
    created_at timestamptz NOT NULL DEFAULT now(),  -- when they asked to join
    joined_at  timestamptz,                         -- when they were approved

    PRIMARY KEY (club_id, user_id)
);
CREATE INDEX club_members_user_idx ON club_members (user_id);

-- Members of the club can see the ride and ask to join, also when it is invite-only.
ALTER TABLE rides ADD COLUMN club_id uuid REFERENCES clubs (id) ON DELETE SET NULL;
CREATE INDEX rides_club_idx ON rides (club_id) WHERE club_id IS NOT NULL;

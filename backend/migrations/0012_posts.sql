-- Photos live in the database for now, so a backup has everything. The phone makes them small
-- first. If they outgrow the server, only src/community/photos.rs has to change.
CREATE TABLE photos (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id   uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    image      bytea NOT NULL,
    created_at timestamptz NOT NULL DEFAULT now()
);
-- A JPEG can't be made smaller, so Postgres shouldn't try.
ALTER TABLE photos ALTER COLUMN image SET STORAGE EXTERNAL;
CREATE INDEX photos_owner_idx ON photos (owner_id, created_at);

ALTER TABLE users ADD COLUMN photo_id uuid REFERENCES photos (id) ON DELETE SET NULL;
CREATE INDEX users_photo_idx ON users (photo_id) WHERE photo_id IS NOT NULL;

-- Every logged-in rider can see a post, unless one blocked the other.
CREATE TABLE posts (
    id         uuid PRIMARY KEY DEFAULT uuidv7(),  -- in order of time, so newest first is quick
    author_id  uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    text       text CHECK (length(text) BETWEEN 1 AND 1000),
    photo_id   uuid UNIQUE REFERENCES photos (id),
    ride_id    uuid REFERENCES rides (id) ON DELETE SET NULL,
    created_at timestamptz NOT NULL DEFAULT now(),
    CHECK (text IS NOT NULL OR photo_id IS NOT NULL)
);
CREATE INDEX posts_author_idx ON posts (author_id, id);
CREATE INDEX posts_ride_idx ON posts (ride_id);

CREATE TABLE post_likes (
    post_id uuid NOT NULL REFERENCES posts (id) ON DELETE CASCADE,
    user_id uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    PRIMARY KEY (post_id, user_id)
);
CREATE INDEX post_likes_user_idx ON post_likes (user_id);

CREATE TABLE post_comments (
    id         uuid PRIMARY KEY DEFAULT uuidv7(),
    post_id    uuid NOT NULL REFERENCES posts (id) ON DELETE CASCADE,
    author_id  uuid NOT NULL REFERENCES users (id) ON DELETE CASCADE,
    text       text NOT NULL CHECK (length(text) BETWEEN 1 AND 500),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX post_comments_post_idx ON post_comments (post_id, id);
CREATE INDEX post_comments_author_idx ON post_comments (author_id, id);

-- A report can be about a post. The moderator can then delete it.
ALTER TABLE reports ADD COLUMN post_id uuid REFERENCES posts (id) ON DELETE SET NULL;
CREATE INDEX reports_post_idx ON reports (post_id) WHERE post_id IS NOT NULL;

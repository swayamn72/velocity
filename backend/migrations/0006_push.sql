-- A phone's notification address belongs to its newest login only.
CREATE UNIQUE INDEX sessions_push_token_idx ON sessions (push_token) WHERE push_token IS NOT NULL;

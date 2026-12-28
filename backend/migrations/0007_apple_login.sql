-- Apple's permanent ID for a rider, for accounts made with Sign in with Apple.
ALTER TABLE users ADD COLUMN apple_id text UNIQUE;
ALTER TABLE users DROP CONSTRAINT login_required_if_active;
ALTER TABLE users ADD CONSTRAINT login_required_if_active
    CHECK (deleted_at IS NOT NULL OR google_id IS NOT NULL OR apple_id IS NOT NULL);

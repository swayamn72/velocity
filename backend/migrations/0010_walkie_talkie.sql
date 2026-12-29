-- The walkie-talkie has two channels: one for everyone, and a closed one. The host is always
-- in the closed one and chooses the others. Voice itself is never stored.
ALTER TABLE ride_members ADD COLUMN in_closed_channel boolean NOT NULL DEFAULT false;

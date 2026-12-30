-- Small things the new design of the apps needs.

-- A ride can also be open to the riders who follow the host.
ALTER TABLE rides DROP CONSTRAINT rides_visibility_check;
ALTER TABLE rides ADD CONSTRAINT rides_visibility_check
    CHECK (visibility IN ('public', 'followers', 'invite_only'));

-- The rider took a signal back, such as "I'm OK now" after asking for help.
ALTER TABLE ride_signals ADD COLUMN over_at timestamptz;

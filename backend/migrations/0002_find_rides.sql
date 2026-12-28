-- Finding rides nearby, and indexes for the jobs that run every minute.

-- The start point moved to the nearest corner of a grid of squares about 2 km wide.
-- Searches use only this. With the exact point, someone could search from several places,
-- compare the distances and work out where a ride really starts.
ALTER TABLE rides ADD COLUMN start_rough geography(Point, 4326)
    GENERATED ALWAYS AS (ST_SnapToGrid(start_point::geometry, 0.02)::geography) STORED;

-- "Rides near me". It holds only rides that can be found, so it stays small and fast
-- however many past rides there are.
CREATE INDEX rides_nearby_idx ON rides USING gist (start_rough)
    WHERE status = 'scheduled' AND visibility = 'public';

-- Nothing searches by the exact point, and the next index replaces the second one.
DROP INDEX rides_start_point_idx;
DROP INDEX rides_upcoming_idx;

-- Closing forgotten rides and deleting expired sessions.
CREATE INDEX rides_scheduled_idx ON rides (starts_at) WHERE status = 'scheduled';
CREATE INDEX rides_live_idx ON rides (started_at) WHERE status = 'live';
CREATE INDEX sessions_expires_idx ON sessions (expires_at);

-- The daily limit on reports.
CREATE INDEX reports_reporter_idx ON reports (reporter_id, created_at);

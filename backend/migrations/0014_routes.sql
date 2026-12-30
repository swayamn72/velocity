-- The planned road of a ride, so that everyone in the group follows the same one.
-- It belongs to exactly these places (lat, lng, lat, lng, ...). If the host changes a place,
-- the server notices the difference and asks for a new route.
CREATE TABLE ride_routes (
    ride_id uuid PRIMARY KEY REFERENCES rides (id) ON DELETE CASCADE,
    places  float8[] NOT NULL,
    route   jsonb NOT NULL
);

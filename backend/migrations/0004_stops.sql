-- Planned stops between the start and the destination, in order.
CREATE TABLE ride_stops (
    ride_id  uuid NOT NULL REFERENCES rides (id) ON DELETE CASCADE,
    position smallint NOT NULL CHECK (position BETWEEN 1 AND 10),
    point    geography(Point, 4326) NOT NULL,
    name     text NOT NULL CHECK (length(name) BETWEEN 1 AND 200),

    PRIMARY KEY (ride_id, position)
);

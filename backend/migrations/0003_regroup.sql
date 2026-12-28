-- Where the host or lead wants the group to meet. Only shown while the ride is live.
ALTER TABLE rides
    ADD COLUMN regroup_point geography(Point, 4326),
    ADD COLUMN regroup_name  text CHECK (length(regroup_name) BETWEEN 1 AND 200),
    ADD CHECK ((regroup_point IS NULL) = (regroup_name IS NULL));

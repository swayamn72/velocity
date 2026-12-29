-- What kind of ride it is, so riders can find one that suits them. It is only advice: the
-- host still decides who joins. Pace is about breaks, never about speed.
ALTER TABLE rides
    ADD COLUMN pace          text NOT NULL DEFAULT 'relaxed'
                             CHECK (pace IN ('relaxed', 'steady')),
    ADD COLUMN experience    text NOT NULL DEFAULT 'anyone'
                             CHECK (experience IN ('anyone', 'some', 'experienced')),
    ADD COLUMN min_engine_cc integer NOT NULL DEFAULT 0  -- 0 means any bike
                             CHECK (min_engine_cc BETWEEN 0 AND 2500);

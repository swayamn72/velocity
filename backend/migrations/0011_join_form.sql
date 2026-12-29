-- The host can ask riders a few things before they join. Empty means that nothing is asked.
-- It holds {"phone": bool, "licence": bool, "questions": [text]}.
ALTER TABLE rides ADD COLUMN join_form jsonb;

-- What a rider filled in: {"phone": text, "has_licence": bool, "questions": [{question, answer}]}.
-- Only the host sees it. It is deleted when the rider is out, or 30 days after the ride.
ALTER TABLE ride_members ADD COLUMN answers jsonb;
CREATE INDEX ride_members_answers_idx ON ride_members (ride_id) WHERE answers IS NOT NULL;

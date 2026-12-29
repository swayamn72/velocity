-- What riders paid for each other during a ride. Amounts are in paise, so they are exact.
CREATE TABLE ride_expenses (
    id         uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    ride_id    uuid NOT NULL REFERENCES rides (id) ON DELETE CASCADE,
    paid_by    uuid NOT NULL REFERENCES users (id),
    title      text NOT NULL,                      -- e.g. Breakfast
    amount     bigint NOT NULL CHECK (amount > 0),
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ride_expenses_ride_idx ON ride_expenses (ride_id);

-- The riders who share the cost equally. The payer is only in it if they share it too.
CREATE TABLE expense_shares (
    expense_id uuid NOT NULL REFERENCES ride_expenses (id) ON DELETE CASCADE,
    user_id    uuid NOT NULL REFERENCES users (id),

    PRIMARY KEY (expense_id, user_id)
);

-- When something for a bike is due. Private to the owner.
CREATE TABLE bike_reminders (
    bike_id uuid NOT NULL REFERENCES bikes (id) ON DELETE CASCADE,
    kind    text NOT NULL CHECK (kind IN ('service', 'insurance', 'pollution', 'registration')),
    due_on  date NOT NULL,

    PRIMARY KEY (bike_id, kind)
);

-- Moderators read reports. There is no button for this: set it by hand in the database.
ALTER TABLE users
    ADD COLUMN is_moderator boolean NOT NULL DEFAULT false,
    ADD COLUMN suspended_at timestamptz;           -- can't log in while this is set

CREATE TABLE IF NOT EXISTS lost_items (
    id           SERIAL PRIMARY KEY,
    applicant_id INTEGER NOT NULL,
    item         TEXT NOT NULL,
    place        TEXT NOT NULL,
    days_ago     INTEGER NOT NULL DEFAULT 0,
    found        BOOLEAN NOT NULL DEFAULT FALSE
);

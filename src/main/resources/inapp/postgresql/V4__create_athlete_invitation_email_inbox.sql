CREATE TABLE athlete_invitation_email (
    event_id UUID PRIMARY KEY,
    invitation_id BIGINT NOT NULL CHECK (invitation_id > 0),
    generation BIGINT NOT NULL CHECK (generation > 0),
    UNIQUE (invitation_id, generation)
);

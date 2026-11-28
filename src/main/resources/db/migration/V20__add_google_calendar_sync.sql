ALTER TABLE reservations
    ADD COLUMN google_synced BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN google_event_id VARCHAR(255);

CREATE TABLE google_connection
(
    id BIGINT PRIMARY KEY,
    refresh_token TEXT,
    oauth_state VARCHAR(100),
    state_created_at TIMESTAMP WITH TIME ZONE,
    connected_at TIMESTAMP WITH TIME ZONE
);
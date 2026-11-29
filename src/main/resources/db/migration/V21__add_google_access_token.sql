ALTER TABLE google_connection
    ADD COLUMN access_token TEXT,
    ADD COLUMN access_token_expires_at TIMESTAMP WITH TIME ZONE;
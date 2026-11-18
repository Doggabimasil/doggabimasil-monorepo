ALTER TABLE visits ADD COLUMN client_start_id TEXT;

CREATE UNIQUE INDEX idx_visits_uid_client_start_id
    ON visits(uid, client_start_id)
    WHERE client_start_id IS NOT NULL;

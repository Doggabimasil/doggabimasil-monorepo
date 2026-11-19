CREATE TABLE signup_email_challenges (
    id TEXT PRIMARY KEY,
    address_key BLOB NOT NULL,
    code_digest BLOB NOT NULL,
    issued_at INTEGER NOT NULL,
    attempts_left INTEGER NOT NULL CHECK (attempts_left BETWEEN 0 AND 5),
    proof_digest BLOB,
    verified_at INTEGER,
    claimed_uid TEXT
);
CREATE INDEX idx_signup_email_address_time ON signup_email_challenges(address_key, issued_at);
CREATE INDEX idx_signup_email_send_time ON signup_email_challenges(issued_at);

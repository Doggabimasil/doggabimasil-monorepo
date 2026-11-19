CREATE TABLE email_verification_codes (
    uid TEXT PRIMARY KEY REFERENCES users(uid) ON DELETE CASCADE,
    digest BLOB NOT NULL,
    issued_at INTEGER NOT NULL,
    attempts_left INTEGER NOT NULL CHECK (attempts_left BETWEEN 0 AND 5)
);
CREATE INDEX idx_email_verification_codes_issued ON email_verification_codes(issued_at);

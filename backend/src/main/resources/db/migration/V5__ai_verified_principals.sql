-- Verified AI actors are independent of optional service membership.
CREATE TABLE ai_principals (
 uid TEXT PRIMARY KEY,
 member_uid TEXT UNIQUE REFERENCES users(uid) ON DELETE CASCADE
);
INSERT INTO ai_principals(uid,member_uid) SELECT uid,uid FROM users;
CREATE TRIGGER ai_principal_member_link AFTER INSERT ON users BEGIN
 INSERT INTO ai_principals(uid,member_uid) VALUES(NEW.uid,NEW.uid)
 ON CONFLICT(uid) DO UPDATE SET member_uid=NEW.uid;
END;
ALTER TABLE ai_generation_attempts RENAME TO ai_generation_attempts_v4;
ALTER TABLE ai_question_requests RENAME TO ai_question_requests_v4;
ALTER TABLE ai_question_daily_usage RENAME TO ai_question_daily_usage_v4;
DROP INDEX idx_ai_one_retry;
DROP INDEX idx_ai_request_uid_created;
DROP INDEX idx_ai_request_expiry;
CREATE TABLE ai_question_requests (
 request_id TEXT PRIMARY KEY,
 uid TEXT NOT NULL REFERENCES ai_principals(uid) ON DELETE CASCADE,
 client_request_id TEXT NOT NULL,
 fingerprint TEXT NOT NULL,
 context_id TEXT NOT NULL,
 chat_session_id TEXT NOT NULL,
 site_id TEXT NOT NULL REFERENCES sites(site_id),
 story_id TEXT NOT NULL REFERENCES stories(story_id),
 state TEXT NOT NULL CHECK(state IN ('PROCESSING','DELIVERY_PENDING','COMPLETED','CANCELLED','TIMED_OUT','FAILED','RESULT_UNAVAILABLE')),
 result_status TEXT CHECK(result_status IN ('ANSWERED','PARTIAL','INSUFFICIENT_EVIDENCE','REFUSED','NEEDS_CLARIFICATION')),
 charge_state TEXT NOT NULL CHECK(charge_state IN ('RESERVED','PENDING','CHARGED','NOT_CHARGED')),
 delivery_id TEXT,
 quota_day TEXT NOT NULL,
 created_at TEXT NOT NULL,
 deadline_at TEXT NOT NULL,
 expires_at TEXT NOT NULL,
 retry_of_request_id TEXT REFERENCES ai_question_requests(request_id) ON DELETE SET NULL,
 error_code TEXT,
 retry_at TEXT,
 UNIQUE(uid, client_request_id)
);
INSERT INTO ai_question_requests SELECT * FROM ai_question_requests_v4;
CREATE UNIQUE INDEX idx_ai_one_retry ON ai_question_requests(retry_of_request_id) WHERE retry_of_request_id IS NOT NULL;
CREATE INDEX idx_ai_request_uid_created ON ai_question_requests(uid,created_at);
CREATE INDEX idx_ai_request_expiry ON ai_question_requests(expires_at);
CREATE TABLE ai_question_daily_usage (
 uid TEXT NOT NULL REFERENCES ai_principals(uid) ON DELETE CASCADE,
 day_key TEXT NOT NULL,
 charged INTEGER NOT NULL DEFAULT 0 CHECK(charged >= 0),
 reserved INTEGER NOT NULL DEFAULT 0 CHECK(reserved >= 0),
 PRIMARY KEY(uid, day_key)
);
INSERT INTO ai_question_daily_usage SELECT * FROM ai_question_daily_usage_v4;
CREATE TABLE ai_generation_attempts (
 request_id TEXT PRIMARY KEY REFERENCES ai_question_requests(request_id) ON DELETE CASCADE,
 budget_month TEXT NOT NULL,
 budget_refunded INTEGER NOT NULL DEFAULT 0 CHECK(budget_refunded IN (0,1)),
 started_at TEXT NOT NULL,
 finished_at TEXT,
 generation_calls INTEGER,
 embedding_calls INTEGER,
 total_tokens INTEGER
);
INSERT INTO ai_generation_attempts SELECT * FROM ai_generation_attempts_v4;
DROP TABLE ai_generation_attempts_v4;
DROP TABLE ai_question_requests_v4;
DROP TABLE ai_question_daily_usage_v4;

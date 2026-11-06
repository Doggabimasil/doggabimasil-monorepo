-- AI request metadata only: no question/answer text, coordinates, tokens or unkeyed content hashes.
-- User decision 2026-11-03: delete request/idempotency metadata after 24 hours.
CREATE TABLE ai_question_requests (
 request_id TEXT PRIMARY KEY,
 uid TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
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
CREATE UNIQUE INDEX idx_ai_one_retry ON ai_question_requests(retry_of_request_id) WHERE retry_of_request_id IS NOT NULL;
CREATE INDEX idx_ai_request_uid_created ON ai_question_requests(uid, created_at);
CREATE INDEX idx_ai_request_expiry ON ai_question_requests(expires_at);
CREATE TABLE ai_question_daily_usage (
 uid TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
 day_key TEXT NOT NULL,
 charged INTEGER NOT NULL DEFAULT 0 CHECK(charged >= 0),
 reserved INTEGER NOT NULL DEFAULT 0 CHECK(reserved >= 0),
 PRIMARY KEY(uid, day_key)
);
-- Shared question/summary cost-attempt budget. Future summary implementation must reserve from this same bucket.
CREATE TABLE ai_generation_monthly_usage (
 month_key TEXT PRIMARY KEY,
 attempts INTEGER NOT NULL DEFAULT 0 CHECK(attempts >= 0)
);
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

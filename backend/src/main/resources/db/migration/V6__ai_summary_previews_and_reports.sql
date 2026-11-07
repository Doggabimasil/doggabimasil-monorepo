-- No question/answer/summary body is stored in preview metadata.
CREATE TABLE ai_summary_requests (
 uid TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
 client_request_id TEXT NOT NULL,
 fingerprint TEXT NOT NULL,
 preview_id TEXT NOT NULL UNIQUE,
 quota_day TEXT NOT NULL,
 created_at TEXT NOT NULL,
 expires_at TEXT NOT NULL,
 PRIMARY KEY(uid, client_request_id)
);
CREATE INDEX idx_ai_summary_expiry ON ai_summary_requests(expires_at);
CREATE INDEX idx_ai_summary_quota ON ai_summary_requests(uid,quota_day,created_at);
ALTER TABLE reports ADD COLUMN principal_uid TEXT REFERENCES ai_principals(uid) ON DELETE CASCADE;
ALTER TABLE reports ADD COLUMN client_report_id TEXT;
ALTER TABLE reports ADD COLUMN answer_id TEXT;
ALTER TABLE reports ADD COLUMN sources_json TEXT;
CREATE UNIQUE INDEX idx_ai_report_request ON reports(principal_uid,client_report_id) WHERE principal_uid IS NOT NULL;
CREATE UNIQUE INDEX idx_ai_report_answer ON reports(principal_uid,answer_id) WHERE principal_uid IS NOT NULL;
CREATE INDEX idx_report_purge ON reports(purge_at);
-- Final collection owner writes these only inside AiSummaryBridge.commit.
-- source_ids are manifest source IDs, NOT rag_chunks.chunk_id.
ALTER TABLE chat_summaries ADD COLUMN sources_json TEXT NOT NULL DEFAULT '[]' CHECK(json_valid(sources_json));
ALTER TABLE chat_summaries ADD COLUMN preview_id TEXT;

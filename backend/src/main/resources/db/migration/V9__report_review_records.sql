-- Processing metadata follows the report's deletion/90-day retention boundary.
-- Do not duplicate answer text, source snapshots, questions or reporter identity here.
CREATE TABLE report_review_events (
 event_id INTEGER PRIMARY KEY AUTOINCREMENT,
 report_id INTEGER NOT NULL REFERENCES reports(report_id) ON DELETE CASCADE,
 from_status TEXT NOT NULL CHECK (from_status IN ('received','reviewing')),
 to_status TEXT NOT NULL CHECK (to_status IN ('reviewing','resolved')),
 reviewer TEXT NOT NULL CHECK (length(reviewer) BETWEEN 1 AND 64),
 outcome TEXT CHECK (outcome IN ('content_fix_required','source_fix_required','safety_fix_required','no_action')),
 finding TEXT,
 created_at TEXT NOT NULL,
 CHECK ((to_status='reviewing' AND outcome IS NULL AND finding IS NULL) OR
        (to_status='resolved' AND outcome IS NOT NULL AND finding IS NOT NULL AND length(trim(finding)) BETWEEN 1 AND 1000))
);
CREATE INDEX idx_report_review_events ON report_review_events(report_id,event_id);

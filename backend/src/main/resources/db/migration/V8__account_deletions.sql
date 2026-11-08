CREATE TABLE account_deletions (
 uid TEXT PRIMARY KEY, requested_at TEXT NOT NULL, active_deadline TEXT NOT NULL,
 backup_deadline TEXT NOT NULL, completed_at TEXT, attempts INTEGER NOT NULL DEFAULT 0
);

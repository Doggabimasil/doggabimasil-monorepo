-- 도깨비마실 서버 SQLite 스키마 (첫 출시 8개 테이블, reviews는 후속)
-- 기준: 최종 기획안 22쪽(C06) · docs/prd/auth-database.md v0.9 · common.md D02·D05·D06·D09
-- 시간은 모두 UTC ISO-8601 TEXT (예: 2026-11-01T09:00:00Z)

-- [회원] Firebase UID를 그대로 PK로 사용
CREATE TABLE IF NOT EXISTS users (
    uid            TEXT PRIMARY KEY,                 -- Firebase Auth UID
    nickname       TEXT NOT NULL,
    provider       TEXT NOT NULL CHECK (provider IN ('google', 'email')),
    terms_version  TEXT NOT NULL,                    -- 동의한 약관 버전
    agreed_at      TEXT NOT NULL,
    age_confirmed  INTEGER NOT NULL DEFAULT 0 CHECK (age_confirmed IN (0, 1)),  -- 만 14세 이상 확인 (D06)
    status         TEXT NOT NULL DEFAULT 'active' CHECK (status IN ('active', 'deletion_pending')),  -- 삭제 대기 시 개인 API 차단 (AUTH04)
    deletion_requested_at TEXT,                      -- 7일 이내 삭제·30일 이내 백업 만료 기준 (D05)
    created_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
);

-- [콘텐츠] 유적지 3곳
CREATE TABLE IF NOT EXISTS sites (
    site_id          TEXT PRIMARY KEY,               -- 'JEONGNEUNG' | 'UIREUNG' | 'SIMWOOJANG'
    name             TEXT NOT NULL,
    lat              REAL NOT NULL,
    lng              REAL NOT NULL,
    category         TEXT NOT NULL,                  -- 분류: 예) 조선왕릉, 근대 문화유산
    open_hours       TEXT,                           -- 예: '09:00-18:00 (월 휴무)'
    persona          TEXT NOT NULL                   -- 1인칭 도슨트 인물
);

-- [콘텐츠] 고정 해설 (음성은 서버 파일, DB에는 경로만)
CREATE TABLE IF NOT EXISTS stories (
    story_id    TEXT PRIMARY KEY,
    site_id     TEXT NOT NULL REFERENCES sites(site_id),
    seq         INTEGER NOT NULL,                    -- 관람 순서
    title       TEXT NOT NULL,
    script      TEXT NOT NULL,                       -- 대본
    audio_path  TEXT,                                -- 예: audio/jeongneung/01.mp3
    UNIQUE (site_id, seq)
);

-- [콘텐츠] RAG 검수 자료 조각
CREATE TABLE IF NOT EXISTS rag_chunks (
    chunk_id       TEXT PRIMARY KEY,
    site_id        TEXT NOT NULL REFERENCES sites(site_id),
    content        TEXT NOT NULL,                    -- 300~500자
    source_title   TEXT,
    source_url     TEXT NOT NULL,
    collected_at   TEXT NOT NULL,                    -- 수집일
    embedding      BLOB,                             -- float32 x 768 = 3072 bytes (little-endian)
    embed_model    TEXT,                             -- 예: gemini-embedding-2
    embed_version  TEXT,
    reviewed_at    TEXT                              -- 검수일 (NULL이면 미검수 → 검색 제외)
);
CREATE INDEX IF NOT EXISTS idx_rag_chunks_site ON rag_chunks(site_id);

-- [활동] 해설 시작 기록 (현장 방문 인증 아님, 이동 경로 미저장)
CREATE TABLE IF NOT EXISTS visits (
    visit_id    INTEGER PRIMARY KEY AUTOINCREMENT,
    uid         TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    site_id     TEXT NOT NULL REFERENCES sites(site_id),
    story_id    TEXT REFERENCES stories(story_id),   -- 원섭 해설 계약에서 확정
    started_at  TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now'))
);
CREATE INDEX IF NOT EXISTS idx_visits_uid ON visits(uid);

-- [활동] 개인 도감 — (uid, story_id) 중복 저장 방지. 재저장 시 획득일 변경 금지 → INSERT OR IGNORE 사용
CREATE TABLE IF NOT EXISTS collection (
    uid          TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    story_id     TEXT NOT NULL REFERENCES stories(story_id),
    acquired_at  TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
    PRIMARY KEY (uid, story_id)
);

-- [활동] 대화 요약 — 사용자·이야기별 최신 1개만 (D02, COLL02). 과거 버전·대화 원문 미보관
CREATE TABLE IF NOT EXISTS chat_summaries (
    summary_id  INTEGER PRIMARY KEY AUTOINCREMENT,
    uid         TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    story_id    TEXT NOT NULL REFERENCES stories(story_id),
    summary     TEXT NOT NULL,                       -- 최대 3문장 (D03)
    source_ids  TEXT NOT NULL DEFAULT '[]',          -- JSON 배열: ["jn-001","jn-004"]
    created_at  TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
    updated_at  TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),  -- 교체 시 갱신
    UNIQUE (uid, story_id)
);

-- DEFAULT는 INSERT에만 적용되므로 요약 교체(UPDATE·UPSERT) 시 updated_at을 갱신한다. 직접 지정한 값은 그대로 둔다.
CREATE TRIGGER IF NOT EXISTS trg_chat_summaries_updated_at
AFTER UPDATE ON chat_summaries
FOR EACH ROW WHEN NEW.updated_at = OLD.updated_at
BEGIN
    UPDATE chat_summaries
    SET updated_at = strftime('%Y-%m-%dT%H:%M:%SZ', 'now')
    WHERE summary_id = NEW.summary_id;
END;

-- [운영] AI 답변 신고 — 신고한 답변만 증거로 보관, 처리 후 파기
CREATE TABLE IF NOT EXISTS reports (
    report_id    INTEGER PRIMARY KEY AUTOINCREMENT,
    uid          TEXT REFERENCES users(uid) ON DELETE CASCADE,   -- 계정 삭제 시 신고도 삭제 (D05)
    site_id      TEXT NOT NULL REFERENCES sites(site_id),
    story_id     TEXT REFERENCES stories(story_id),
    question     TEXT,
    answer_text  TEXT NOT NULL,
    source_ids   TEXT NOT NULL DEFAULT '[]',
    reason       TEXT NOT NULL CHECK (reason IN ('wrong_fact', 'no_source', 'inappropriate', 'etc')),
    detail       TEXT,
    status       TEXT NOT NULL DEFAULT 'received' CHECK (status IN ('received', 'reviewing', 'resolved')),
    created_at   TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
    handled_at   TEXT,
    purge_at     TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now', '+90 days'))  -- 접수일+90일 (D05)
);

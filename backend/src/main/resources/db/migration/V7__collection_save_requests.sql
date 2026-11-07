-- 도감 저장 요청 재전송 기록 (지훈 · COLL01~03 · 공통 D05).
-- 같은 UID · saveRequestId · 같은 내용이면 처음 처리 결과를 그대로 돌려주고 다시 반영하지 않는다.
-- 같은 ID로 내용을 바꾸면 거절한다. 요청 내용은 해시만 남긴다(청취 구간 · 요약 본문 원문 없음).
-- 저장이 실패·롤백되면 기록하지 않으므로, 실패한 요청은 같은 ID로 다시 시도할 수 있다.
-- 회원 삭제 시 함께 지운다.
CREATE TABLE IF NOT EXISTS collection_save_requests (
    uid             TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    save_request_id TEXT NOT NULL,
    request_hash    TEXT NOT NULL,
    story_id        TEXT NOT NULL,
    mode            TEXT NOT NULL CHECK (mode IN ('STORY_ONLY', 'WITH_SUMMARY')),
    result          TEXT NOT NULL CHECK (result IN ('CREATED', 'ALREADY_COLLECTED')),
    summary_result  TEXT NOT NULL DEFAULT 'NONE' CHECK (summary_result IN ('NONE', 'SAVED', 'REPLACED')),
    acquired_at     TEXT NOT NULL,
    created_at      TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
    PRIMARY KEY (uid, save_request_id)
);

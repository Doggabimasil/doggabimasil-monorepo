-- 장소 북마크는 청취·도감 수집과 별개다. 회원 삭제 시 함께 정리한다.
CREATE TABLE site_bookmarks (
    uid TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
    site_id TEXT NOT NULL REFERENCES sites(site_id),
    saved_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%SZ', 'now')),
    PRIMARY KEY (uid, site_id)
);

#!/usr/bin/env python3
"""첫 출시 이야기 3행을 운영 SQLite DB에 1회 등록한다(없을 때만).

사용: seed_stories.py --db /srv/doggabi/data/doggabimasil.db [--apply]
--apply 없이 실행하면 현재 상태와 할 일만 출력한다. 서버를 멈춘 상태에서 실행하고 DB 백업을 먼저 남긴다.

Flyway 시드는 sites만 넣고 stories는 넣지 않는다(로컬 프로필의 CollectionLocalSeed만 넣는다). 질문·도감·북마크 API는
stories(story_id, site_id) 행이 있어야 하므로, 서버 저장소에 정식 마이그레이션이 들어가기 전까지 이 도구로 같은 식별자를
등록한다. 식별자·제목은 CollectionLocalSeed·앱 CollectionArt·콘텐츠 패키지 content-info와 같다. 합성·데모 값은 넣지 않는다.
"""
import argparse
import sqlite3
import sys
from pathlib import Path

STORIES = (
    ("JEONGNEUNG-01", "JEONGNEUNG", 1, "도성 밖으로 옮겨진 능"),
    ("UIREUNG-01", "UIREUNG", 1, "위아래로 놓인 두 봉분"),
    ("SIMWOOJANG-01", "SIMWOOJANG", 1, "북쪽을 향한 집"),
)


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--db", required=True, help="DB_PATH와 같은 SQLite 파일의 절대 경로")
    ap.add_argument("--apply", action="store_true", help="실제로 INSERT 한다(기본은 점검만)")
    args = ap.parse_args()
    db = Path(args.db)
    if not db.is_absolute() or not db.is_file():
        sys.exit("--db는 존재하는 절대 경로여야 함")
    conn = sqlite3.connect(db)
    conn.execute("PRAGMA foreign_keys=ON")
    sites = {row[0] for row in conn.execute("SELECT site_id FROM sites")}
    missing_sites = [s for _, s, _, _ in STORIES if s not in sites]
    if missing_sites:
        sys.exit(f"sites에 {missing_sites}가 없음 — Flyway 마이그레이션이 적용된 DB인지 확인")
    todo, conflicts, present = [], [], []
    for story, site, seq, title in STORIES:
        row = conn.execute("SELECT site_id, seq, title FROM stories WHERE story_id=?", (story,)).fetchone()
        if row:
            if (row[0], row[1]) != (site, seq):
                conflicts.append(f"{story}: 기존 행이 {row[0]}/{row[1]} — 식별자 충돌, 수동 확인 필요")
            else:
                present.append(f"{story} ({row[2]})")
            continue
        occupied = conn.execute("SELECT story_id FROM stories WHERE site_id=? AND seq=?", (site, seq)).fetchone()
        if occupied:
            conflicts.append(f"{site} seq {seq}: 다른 이야기 {occupied[0]}가 차지함 — 수동 확인 필요")
            continue
        todo.append((story, site, seq, title))
    for line in present:
        print("PRESENT ", line)
    for line in conflicts:
        print("CONFLICT", line)
    for story, site, seq, title in todo:
        print("TO_ADD  ", story, site, seq, title)
    if conflicts:
        return 1
    if not todo:
        print("RESULT nothing to do")
        return 0
    if not args.apply:
        print("RESULT dry-run; --apply 로 등록")
        return 0
    with conn:
        conn.executemany("INSERT INTO stories(story_id, site_id, seq, title, script) VALUES(?,?,?,?,'')", todo)
    print(f"RESULT inserted {len(todo)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

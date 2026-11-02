# 노션 ↔ GitHub 문서 관리

원문: https://app.notion.com/p/4071e85ee44d805ba5aafd6098e0b2e1

대상: Doggabimasil/doggabimasil-monorepo의 `docs` 브랜치, `docs/notion/`.

## 문서

- [팀 메인](pages/home.md)
- [팀 규칙](pages/rules.md)
- [매주 체크리스트](pages/weekly-checklist.md)
- [공통 정책·완료 기준](pages/common-policy.md)
- [백로그 운영·작성 양식](pages/backlog-guide.md)
- [회의록](databases/meetings.md) — 4개
- [팀원 정보](databases/members.md) — 5명
- [개발 스프린트·회고](databases/sprints.md) — 2개
- [작업 보드](databases/tasks.md) — 73개
- [기존 PRD](../prd/00-root.md)

## 수정 방법

일반 페이지는 pages/*.md를 수정합니다. DB 항목은 databases/*.md 안의 해당 페이지 ID 아래 속성 JSON과 본문을 수정합니다. 페이지 ID·관계 URL·구획 표시는 유지합니다. 상태와 일정은 실제 근거가 있을 때만 수정합니다.

노션의 컬럼·콜아웃·미디어 등은 원래 구조를 보존하기 위해 Notion Markdown 태그를 유지했습니다. 첨부파일은 원문 참조이며 바이너리를 저장소에 복제한 것은 아닙니다. 보드의 색상·뷰·레이아웃은 노션에서 관리합니다. 이 폴더는 89개 페이지의 본문과 DB 속성을 관리하며 댓글·첨부파일 바이너리·과거 버전은 동기화하지 않습니다.

## 양방향 동기화 규칙

마지막 성공 상태는 .sync/baseline.json입니다. 현재 노션, 현재 GitHub, 기준 상태를 비교합니다.

1. 노션만 바뀌면 GitHub에 반영하고 커밋합니다.
2. GitHub만 바뀌면 연결된 노션 페이지의 변경 부분만 반영합니다.
3. 양쪽 내용이 같으면 기준만 갱신합니다.
4. 같은 본문·속성을 양쪽에서 다르게 수정하면 덮어쓰지 않고 충돌 내용을 보고합니다. 서로 다른 항목의 변경은 개별 반영합니다.
5. 삭제는 자동 전파하지 않습니다. 새 페이지는 실제 자식·DB 소속을 확인해 추가합니다. 조회 실패·누락·잘림을 삭제로 판단하지 않습니다.
6. 노션 재조회와 GitHub SHA 확인 후 쓰고, 성공한 항목만 기준을 갱신합니다. 변경이 없으면 커밋하지 않습니다.
7. 기존 docs/prd는 별도 기준 문서입니다. 자동으로 정책을 재작성하거나 이 폴더와 서로 덮어쓰지 않습니다. 불일치는 보고합니다.

ChatGPT 자동화가 연결 도구를 통해 1시간마다 확인하는 방식입니다. 실시간 웹훅이나 GitHub Actions 실행은 아닙니다. 연결 해제·서비스 제한·충돌이 있으면 해당 항목을 보류하고 보고합니다.

## 로컬에서 받기

작업 중인 변경을 먼저 커밋하거나 stash한 뒤 실행합니다.

```powershell
cd C:\Users\hyj01\StudioProjects\doggabimasil
git fetch origin
git switch docs
git pull --ff-only origin docs
```

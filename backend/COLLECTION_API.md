# 도깨비 도감 API

도감 명세 v0.2(`docs/spec/06-collection-integration.md`, spec/coll-v0.2 브랜치)의 첫 출시 범위 구현. 모든 요청은 `Authorization: Bearer <Firebase ID 토큰>`이 필요하고, 회원 개인 기능 공통 판정(`@CurrentMember`: 등록 회원 · 삭제 대기 아님 · 이메일 인증 완료)을 거친다. 오류는 공통 형식 `{code, message, retryable, retryAt}`이다.

## 범위

| 포함 | 아직 안 함 (이유) |
|---|---|
| 도깨비불 3칸 목록 · 이야기 상세 · 이야기만 저장(STORY_ONLY) | 대화 요약 저장(WITH_SUMMARY): [요약·신고 계약](AI_SUMMARY_REPORT_API.md)의 `AiSummaryBridge.commit` 연결 후 |
| 저장된 대화 요약·출처 **조회** (chat_summaries가 있으면 보여 줌) | 서버가 재생 자체를 확인하는 것: 음원이 앱 안에서 재생되므로 앱이 보낸 청취 구간을 검산한다 |
| 처음 저장할 때 **고유 청취율 80%** 검사 (COLL01 · D11) | |
| 재저장 시 수집 1개 · 획득일 유지 (PK + `ON CONFLICT DO NOTHING`) | `save_requests` 재전송 기록: 요약 저장을 열 때 함께 |

## GET /api/v1/collection

첫 출시 이야기(stories.seq = 1)를 장소 순서(정릉 · 의릉 · 심우장)대로 모두 돌려주고, 내가 모은 칸만 `collected: true`다. 앱은 이 응답 하나로 도깨비불 칸 · 모은 이야기 카드 · 남은 곳 안내를 그린다.

```json
{
  "collectedCount": 1,
  "totalCount": 3,
  "slots": [
    { "siteId": "JEONGNEUNG", "siteName": "정릉", "persona": "신덕왕후",
      "storyId": "JEONGNEUNG-01", "storyTitle": "도성 밖으로 옮겨진 능",
      "collected": true, "acquiredAt": "2026-11-04T05:12:00Z",
      "summary": { "updatedAt": "2026-11-04T05:12:00Z" } },
    { "siteId": "UIREUNG", "siteName": "의릉", "persona": "경종",
      "storyId": "UIREUNG-01", "storyTitle": "위아래로 놓인 두 봉분",
      "collected": false, "acquiredAt": null, "summary": null }
  ]
}
```

## GET /api/v1/collection/{storyId}

내가 모은 이야기 하나. 모으지 않았거나, 다른 회원 것이거나, 없는 이야기면 모두 `404 COLL_NOT_FOUND`(존재 여부를 드러내지 않음). 요약이 없으면 `summary: null` → 앱은 “저장한 대화 요약이 없어요”.

```json
{
  "siteId": "JEONGNEUNG", "siteName": "정릉", "persona": "신덕왕후",
  "storyId": "JEONGNEUNG-01", "storyTitle": "도성 밖으로 옮겨진 능",
  "acquiredAt": "2026-11-04T05:12:00Z",
  "summary": {
    "text": "옛 정릉의 병풍석은 광통교 복구에 쓰였어요.",
    "updatedAt": "2026-11-04T05:12:00Z",
    "sources": [ { "sourceId": "jn-001", "title": "서울 정릉", "url": "https://…" } ]
  }
}
```

## POST /api/v1/collection/saves

사용자가 「도감에 담기」를 눌렀을 때만 보낸다 (자동 저장 없음).

```json
{
  "saveRequestId": "6f1c7f2e-…",
  "storyId": "JEONGNEUNG-01",
  "mode": "STORY_ONLY",
  "listening": { "durationMs": 201000, "segments": [[0, 60000], [75000, 201000]] }
}
```

- `mode`를 빼면 STORY_ONLY. `saveRequestId`는 필수(최대 64자)이며 요약 저장을 열 때 재전송 판별에 쓴다.
- `listening`: 음원 전체 길이와 **실제로 재생된 구간** [시작ms, 끝ms]. 건너뛰기·탐색으로 넘긴 구간은 넣지 않는다. 서버가 구간을 합집합으로 합쳐(같은 구간을 여러 번 들어도 한 번) 고유 청취율을 계산하고, **80% 이상일 때만 처음 저장**한다(79%는 거절). 이미 모은 이야기는 `listening` 없이 재저장해도 `ALREADY_COLLECTED`.

| HTTP | result / code | 앱 처리 |
|---|---|---|
| 201 | `CREATED` | 획득 팝업 (도깨비불 켜짐) |
| 200 | `ALREADY_COLLECTED` | 팝업 없음. 수집·획득일·요약 변경 없음 |
| 403 | `COLL_NOT_ELIGIBLE` | 처음 저장인데 청취 기록 없음·고유 청취율 80% 미만 → 저장 버튼 잠금 |
| 400 | `COLL_MODE_UNSUPPORTED` | WITH_SUMMARY는 아직 미지원 → 이야기만 저장 |
| 400 | `REQUEST_INVALID` | 본문 확인 (saveRequestId·storyId 누락, 모르는 mode, 길이를 넘거나 거꾸로 된 청취 구간) |
| 404 | `COLL_STORY_NOT_FOUND` | 목록 다시 불러오기 |
| 401 / 403 | `AUTH_*` | 공통 인증 처리 (AUTH_API.md) |

## DB

- 새 테이블·마이그레이션 없음. V1의 `collection` · `chat_summaries`를 그대로 쓴다. 회원 삭제 시 `ON DELETE CASCADE`로 함께 지워진다.
- 도감 칸은 `stories.seq = 1`인 이야기다. 이야기 콘텐츠는 해설 담당의 콘텐츠 반영 경로로 들어오며, 그 전에는 목록이 0칸이다.
- 로컬 실행(`./gradlew bootRun`, local 프로필)에서만 `CollectionLocalSeed`가 임시 이야기 3개(`JEONGNEUNG-01` · `UIREUNG-01` · `SIMWOOJANG-01`)를 `INSERT OR IGNORE`로 넣는다. 운영·테스트 DB에는 넣지 않는다. 실제 이야기와 ID가 정해지면 이 임시값을 맞추거나 지운다.

## 요약 저장 선행 계약

미리보기·저장 직전 검증·신고 API는 [AI_SUMMARY_REPORT_API.md](AI_SUMMARY_REPORT_API.md)에 구현 계약을 정리했다. V6는 `chat_summaries.sources_json`과 `preview_id`를 추가한다. 새 요약은 manifest sourceId와 전체 출처 스냅샷을 함께 저장하며 조회는 스냅샷을 우선한다. `WITH_SUMMARY`, 저장 요청 재전송 기록·교체 확인의 최종 연결은 아직 도감 담당 범위다.

# 도깨비 도감 API

도감 명세 v0.2(`docs/spec/06-collection-integration.md`, spec/coll-v0.2 브랜치)의 첫 출시 범위 구현. 모든 요청은 `Authorization: Bearer <Firebase ID 토큰>`이 필요하고, 회원 개인 기능 공통 판정(`@CurrentMember`: 등록 회원 · 삭제 대기 아님 · 이메일 인증 완료)을 거친다. 오류는 공통 형식 `{code, message, retryable, retryAt}`이다.

## 범위

| 포함 | 아직 안 함 (이유) |
|---|---|
| 도깨비불 3칸 목록 · 이야기 상세 · 이야기만 저장(STORY_ONLY) | 서버가 재생 자체를 확인하는 것: 음원이 앱 안에서 재생되므로 앱이 보낸 청취 구간을 검산한다 |
| **대화 요약도 저장(WITH_SUMMARY)**: 서버 미리보기를 [`AiSummaryBridge.commit`](AI_SUMMARY_REPORT_API.md) 안에서 검증 · 저장 | 앱·DB·AI 콘텐츠의 동일 이야기 ID로 실제 회원 통합 검증 (임의 변환 없음) |
| 저장된 대화 요약 · 출처 스냅샷 **조회** | 여러 서버 인스턴스: AI 저장소와 같이 단일 JVM · SQLite 전제 |
| 처음 저장할 때 **고유 청취율 80%** 검사 (COLL01 · D11) | |
| 재저장 시 수집 1개 · 획득일 유지 (PK + `ON CONFLICT DO NOTHING`) | |
| **재전송 기록** (`collection_save_requests`): 같은 요청 ID · 같은 내용 → 처음 결과 | |
| **요약 교체 확인**: 기존 요약은 `replaceConfirmed=true`일 때만 교체 | |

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

내가 모은 이야기 하나. 모으지 않았거나, 다른 회원 것이거나, 없는 이야기면 모두 `404 COLL_NOT_FOUND`(존재 여부를 드러내지 않음). 요약이 없으면 `summary: null` → 앱은 “저장한 대화 요약이 없어요”. `storySources`는 해설 검수표의 공개 이야기 출처이며 요약 유무와 관계없이 제공한다. `summary.sources`는 저장된 대화 요약의 출처로 따로 유지한다. 조회는 요약을 생성하거나 한도를 차감하지 않는다.

현재 이야기 출처 등록은 재생 가능한 정릉 7편 묶음에 해당한다. 다른 이야기의 등록 출처가 없으면 빈 배열을 반환하며 정릉 출처로 대체하지 않는다. 공개 출처 목록만 `src/main/resources/collection/story-sources.json`에 포함하고 개인 평가 자료·대화는 포함하지 않는다.

```json
{
  "siteId": "JEONGNEUNG", "siteName": "정릉", "persona": "신덕왕후",
  "storyId": "JEONGNEUNG-01", "storyTitle": "도성 밖으로 옮겨진 능",
  "acquiredAt": "2026-11-04T05:12:00Z",
  "storySources": [ { "sourceId": "H-J1", "title": "국가유산청 국가유산 디지털 서비스 · 서울 정릉", "url": "https://digital.khs.go.kr/heri/heriDetail.do?ctptNo=1331102080000&ctptUid=13898859675510300826" } ],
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
  "listening": { "durationMs": 1058720, "segments": [[0, 201640], [201640, 846976]] }
}
```

대화 요약도 남길 때 (사용자가 「대화 요약도 남기기」를 고르고 미리보기를 확인한 뒤):

```json
{
  "saveRequestId": "6f1c7f2e-…",
  "storyId": "JEONGNEUNG-01",
  "mode": "WITH_SUMMARY",
  "summaryPreviewId": "10000000-0000-4000-8000-000000000004",
  "replaceConfirmed": false,
  "listening": { "durationMs": 1058720, "segments": [[0, 1058720]] }
}
```

- `mode`를 빼면 STORY_ONLY. `saveRequestId`는 필수(최대 64자).
- **재전송**: 같은 회원 · 같은 `saveRequestId` · 같은 내용이면 다시 반영하지 않고 처음 결과를 `replayed: true`로 돌려준다(HTTP 상태도 처음과 같음). 응답이 끊겨 결과를 모를 때, 두 번 눌렀을 때 쓴다. 같은 ID로 내용(이야기 · 모드 · 미리보기 · 교체 확인 · 청취 구간)을 바꾸면 `409 COLL_REQUEST_ID_REUSED`. 저장이 실패(4xx · 롤백)하면 기록하지 않으므로 같은 ID로 다시 시도할 수 있다.
- **WITH_SUMMARY**: 앱은 요약 본문 · 출처를 보내지 않는다. 서버가 `summaryPreviewId`로 미리보기를 가져와 본인 · 이야기 · 세션 · 만료 · 신고 · 콘텐츠 버전을 검사하고, 같은 트랜잭션에서 청취 자격 · 교체 확인 · 도감 · 요약 · 재전송 기록을 쓴다. 저장 직전에 검증하므로 미리보기 조회가 성공했어도 저장 시점에 거절될 수 있다. 쓰기가 실패하면 미리보기는 소비되지 않는다.
- 이미 요약이 있으면 `replaceConfirmed: true`일 때만 교체한다. 없거나 false면 409이고 기존 요약은 그대로다(사용자가 취소한 것과 같다).
- STORY_ONLY는 기존 요약을 바꾸지 않는다. STORY_ONLY에 `summaryPreviewId`를 넣거나 WITH_SUMMARY에 빼면 400.
- `listening`: 장소의 전체 이야기 묶음 길이와 **실제로 재생된 구간** [시작ms, 끝ms]. 정릉은 기본 해설 + 주제별 6편(총 1,058,720ms)을 음원 순서대로 이어 붙인 고정 타임라인이다. 각 음원의 `offsetMs`에 실제 청취 위치를 더해 전송한다. 음원별 오프셋·길이는 `src/main/resources/collection/jeongneung-listening-bundle.json`을 따른다. 서버는 앱이 보낸 길이를 그대로 신뢰하지 않고 이 등록된 전체 길이와 일치하는지 검사한다. 건너뛰기·탐색으로 넘긴 구간은 넣지 않는다. 서버가 구간을 합집합으로 합쳐(같은 구간을 여러 번 들어도 한 번) 고유 청취율을 계산하고, **80% 이상일 때만 처음 저장**한다(79%는 거절). 이미 모은 이야기는 `listening` 없이 재저장해도 `ALREADY_COLLECTED`.

응답:

```json
{ "result": "CREATED", "storyId": "JEONGNEUNG-01", "siteId": "JEONGNEUNG",
  "acquiredAt": "2026-11-04T05:12:00Z", "summary": "SAVED", "replayed": false }
```

`summary`: `NONE`(요약 안 바꿈) · `SAVED`(처음 저장) · `REPLACED`(교체).

| HTTP | result / code | 앱 처리 |
|---|---|---|
| 201 | `CREATED` | 획득 팝업 (도깨비불 켜짐). `replayed: true`이고 이 요청으로 이미 팝업을 띄웠으면 다시 띄우지 않는다 |
| 200 | `ALREADY_COLLECTED` | 팝업 없음. 획득일 유지. `summary`가 SAVED/REPLACED면 요약만 저장됨 |
| 403 | `COLL_NOT_ELIGIBLE` | 처음 저장인데 청취 기록 없음·고유 청취율 80% 미만 → 저장 버튼 잠금 |
| 409 | `COLL_REPLACE_CONFIRM_REQUIRED` | 「기존 요약을 바꿀까요?」 → 바꾸기: `replaceConfirmed: true`로 다시 / 취소: 저장 안 함 (기존 유지) |
| 409 | `COLL_REQUEST_ID_REUSED` | 같은 ID로 다른 내용. 새 저장이면 새 ID |
| 410 | `COLL_PREVIEW_INVALID` | 만료 · 신고 접수 · 세션 종료 · 남의 미리보기. 미리보기를 버리고 「이야기만 저장」 또는 사용자가 고르는 새 요약 생성 (자동 재생성 없음) |
| 400 | `REQUEST_INVALID` | 본문 확인 (saveRequestId·storyId 누락, 모르는 mode, 모드와 맞지 않는 summaryPreviewId, 길이를 넘거나 거꾸로 된 청취 구간) |
| 404 | `COLL_STORY_NOT_FOUND` | 목록 다시 불러오기 |
| 401 / 403 | `AUTH_*` | 공통 인증 처리 (AUTH_API.md) |

## DB

- V1의 `collection` · `chat_summaries`(+ V6의 `sources_json` · `preview_id`)와 V7의 `collection_save_requests`를 쓴다. 회원 삭제 시 `ON DELETE CASCADE`로 함께 지워진다.
- `chat_summaries`에 저장하는 값: `summary`=미리보기 본문, `source_ids`=manifest **sourceId** 배열(chunkId 아님), `sources_json`=출처 전체 스냅샷, `preview_id`=미리보기 ID. 상세 조회는 스냅샷의 제목 · 원문 링크를 보여 준다.
- `collection_save_requests`는 요청 내용의 SHA-256 해시와 결과(result · summary · acquiredAt)만 남긴다. 청취 구간 · 요약 원문은 넣지 않는다.
- 도감 칸은 `stories.seq = 1`인 이야기다. 이야기 콘텐츠는 해설 담당의 콘텐츠 반영 경로로 들어오며, 그 전에는 목록이 0칸이다.
- 로컬 실행(`./gradlew bootRun`, local 프로필)에서만 `CollectionLocalSeed`가 첫 출시 식별자 3개(`JEONGNEUNG-01` · `UIREUNG-01` · `SIMWOOJANG-01`)를 등록한다. 정릉은 jar에 포함한 검수 대본을 사용하며, 의릉·심우장은 완성 대본 반영 전까지 script가 빈 문자열이다. 운영에는 자동 등록하지 않는다. 기존 작성 콘텐츠는 보존하고, 이전 시드와 모든 필드가 일치하는 임시 대본만 갱신한다.

## 요약 저장 계약

미리보기 · 저장 직전 검증 · 신고 API는 [AI_SUMMARY_REPORT_API.md](AI_SUMMARY_REPORT_API.md)를 따른다. 이 API는 `AiSummaryBridge.commit(uid, storyId, previewId, replay, write)`를 트랜잭션 밖에서 부르고, `replay`에서 재전송 기록을, `write`에서 청취 자격 · 교체 확인 · 수집 삽입 · 요약 UPSERT · 재전송 기록을 처리한다.

- 이야기 ID는 변환하지 않는다. 미리보기의 `storyId`가 도감 이야기와 다르면 저장할 수 없다(410). 앱 · stories · manifest가 같은 이야기 ID를 쓰는 콘텐츠에서만 요약 저장이 된다.
- 테스트(`CollectionApiTests`)는 브리지 계약(재전송 먼저 → 미리보기 확인 → 쓰기 → 커밋 후 소비)을 흉내 내 도감 쪽 처리를 확인한다. 미리보기 자체의 만료 · 신고 · 세션 검증은 `AiApiTests`가 확인한다.

## 전체 이야기 청취 기준 (2026-11-09)

- 정릉 기본 해설 100%만으로는 수집할 수 없다. 기본 + 주제별 6편의 고유 청취 구간 합이 전체의 80% 이상이어야 한다. 매 편 80%가 아닌 재생시간 가중 합산이다.
- 총 1,058,720ms 중 846,976ms부터 가능하다. 같은 음원 반복은 한 번만 세고, 서로 다른 음원은 오프셋이 달라 별개 구간으로 계산한다.
- 기존 수집 항목·획득일·요약 교체 자격은 유지한다. 아직 수집하지 않은 정릉의 이전 앱(기본 음원 길이만 전송)은 `COLL_NOT_ELIGIBLE`로 거절된다. 새 프론트와 함께 통합 검증한 뒤 반영한다.
- 음원 추가·교체 시 프론트 자산과 서버 등록 메타데이터를 함께 갱신한다. 원본 음원 SHA-256과 묶음 버전은 메타데이터에 남긴다. 임의의 새 길이·순서로 구간을 다시 해석하지 않는다.
- 이는 기기에서 보고한 재생 구간의 검산이며 실제 청취·위치 조작 방지를 증명하지 않는다. 청취 기록은 현재 세션 메모리에만 유지한다.

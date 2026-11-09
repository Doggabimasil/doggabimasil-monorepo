# 도깨비마실 도감·통합 상세 설계 초안

[기능 PRD](../prd/06-collection-integration.md) · [SPEC 작성 가이드](../guides/02-spec.md) · [기능별 개발 백로그](../planning/feature-backlog.md)

상태: 초안 v0.2 · 2026-11-02 · 작성 지훈 (v0.1 입력·출력 표에 API·DB·상태 설계 제안 추가). **제안**으로 표시한 경로·필드·오류 코드·스키마는 관련 담당자와 연결 실험으로 확정하기 전까지 최종 명세가 아니다. 제품 동작·범위는 기능 PRD v1.1을 따른다.

## 1. 용어

| 용어 | 뜻 |
|---|---|
| 이야기 | 장소의 기본 해설 단위. 첫 출시는 장소당 1개 (정릉·의릉·심우장 = 3개) |
| 수집 | 회원이 저장한 이야기 1건. 사용자·이야기별 최대 1개, 최초 저장 시각이 획득일 |
| 대화 요약 | 사용자가 ‘대화 요약도 남기기’를 고른 경우에만 저장하는 현재 세션 요약. 사용자·이야기별 최신 1개 |
| 청취 자격 | 현장 확인 후 재생한 장소 전체 이야기의 합산 고유 청취율 80% 이상 (D11). AI 답변만으로 생기지 않음 |
| 저장 요청 식별자 | 앱이 저장 버튼을 누를 때 만드는 UUID. 같은 식별자의 재전송은 한 번만 반영 |
| 미리보기 | 민섭의 요약 생성 결과. 서버 DB에 반영되지 않은 상태이며 `previewId`로 가리킴 |

## 2. 기능 간 입력·출력

| 연결 | 입력 | 출력·결과 | 계약 책임 |
|---|---|---|---|
| 저장 가능 판정 | 이야기 식별자, 현재 이야기의 고유 청취율·현장 확인 후 재생 상태 또는 기존 수집 상태 | 저장 가능 여부와 대상 이야기 | 원섭이 청취 자격 전달, 지훈이 UI·저장 요청 연결 |
| 인증 복귀 | 원래 화면·이야기·세션 초안, 연주의 인증 결과 | 최초 로그인 후 같은 초안 / 취소 유지 / 로그아웃·다른 회원 전환 시 폐기 | 연주 인증, 지훈 초안·이동 상태 |
| 요약 미리보기 | 사용자의 명시적 요약 선택, 현재 세션 유효 답변·출처·생성 요청 식별자 | 미리보기 요약·출처 또는 실패·이야기만 저장 선택 | 민섭 생성, 지훈 표시·확인 |
| 최종 저장 | 인증 완료 UID, 이야기, 선택적 요약·출처, 교체 확인, 저장 요청 식별자 | 저장 성공·기존 상태·교체 확인 필요·실패와 조회 가능한 수집 | 지훈 저장·중복 제어, 연주 제약·소유권 검토 |
| 도감 조회 | 인증 완료 UID, 선택한 수집 항목 | 본인 이야기·출처·최신 요약 또는 빈 목록·오류 | 지훈. 재설치·기기 변경 후 서버 원본 조회 |
| 도감 재생 제외 | 수집 항목·저장된 대화 요약 | 조회만 제공하며 해설 재생·다시 듣기 진입을 제공하지 않음 | 지훈·원섭. 기술적 불가가 아닌 서비스 정책이며 도감 조회에 위치 인증을 요구하지 않음 |

신고 접수 성공한 답변을 포함한 미저장 요약은 무효화·저장/재사용 차단하며 기존 저장 요약은 자동 변경하지 않는다. 실패 접수는 기존 자격 유지다. 입력 답변 식별·미리보기 버전·저장 직전 유효성 검증과 신고/생성/저장 순서의 원자성은 AI 담당과 SPEC에서 합의한다. 새 생성은 명시 선택·유효 답변·기존 생성 한도를 조건으로 제공하며 자동 생성하지 않는다.

## 3. 저장 흐름 상태 (앱)

저장 초안은 앱 메모리에만 둔다. 세션 만료·프로세스 종료 후 복원하지 않는다 (D03·D04).

```mermaid
stateDiagram-v2
    [*] --> 잠김: 이야기 선택
    잠김 --> 저장가능: 고유 청취율 80% 이상 (원섭) 또는 기존 수집 있음
    저장가능 --> 로그인필요: 저장 누름 · 비로그인/미인증
    로그인필요 --> 저장시트: 최초 로그인 성공 (같은 초안 유지)
    로그인필요 --> 저장가능: 취소 (저장 없음)
    저장가능 --> 저장시트: 저장 누름 · 로그인 완료
    저장시트 --> 저장중: 이야기만 저장 (기본값)
    저장시트 --> 요약생성중: ‘대화 요약도 남기기’ 선택 · 유효 답변 있음
    요약생성중 --> 미리보기: 생성 성공 (민섭)
    요약생성중 --> 저장시트: 생성 실패 · 이야기만 저장 안내
    미리보기 --> 교체확인: 기존 요약 있음
    미리보기 --> 저장중: 최종 저장
    교체확인 --> 저장중: 교체
    교체확인 --> 저장시트: 취소 (기존 요약 유지)
    저장중 --> 저장완료: 서버 성공
    저장중 --> 저장실패: 서버 오류 응답
    저장중 --> 결과확인: 응답 유실·시간 초과
    결과확인 --> 저장완료: 도감 조회에 수집 있음
    결과확인 --> 저장시트: 도감 조회에 수집 없음 (같은 요청 식별자로 재시도 가능)
    저장실패 --> 저장시트: 재시도
    저장완료 --> [*]
```

| 상태 | 화면 | 메모 |
|---|---|---|
| 잠김 | 저장 버튼 비활성 · “전체 이야기를 80% 이상 들으면 저장할 수 있어요” | 79%는 잠김 유지 |
| 저장시트 | “이야기만 저장”이 선택된 상태 · ‘대화 요약도 남기기’ 체크 (유효 답변 없으면 비활성) | 체크하지 않으면 요약 생성 API 호출·한도 차감 없음 |
| 미리보기 | 요약·출처 · “저장” / “요약 빼고 저장” | 미리보기만으로 DB 변경 없음 |
| 교체확인 | “저장한 요약을 새 요약으로 바꿀까요?” | 취소 시 기존 요약 유지 |
| 저장완료 | 결과가 `CREATED`이고 재전송 응답이 아닐 때만 획득 팝업 | 재저장·요약 교체·결과확인 경로는 팝업 없음 |

장소 변경·대화 종료 확인은 6장 공통 상태 계약의 `contextChangeRequested`를 따른다. 수집 자격 또는 기존 수집이 있으면 저장·버림·취소, 둘 다 없고 AI 대화만 있으면 “아직 저장할 수 없어요”와 돌아가서 듣기·대화 버리기·취소를 보여 준다.

## 4. API (제안)

공통: `Authorization: Bearer <Firebase ID 토큰>`. 인증·이메일 인증·삭제 대기 판정은 연주의 공통 인증 판정을 그대로 사용한다. 경로 접두사 `/api/v1`은 서버 공통 규칙이 정해지면 따른다.

### 4.1 도감 목록 `GET /api/v1/collection`

본인 수집만 반환한다. 장소명·이미지·소개는 예림의 공개 콘텐츠 조회 결과와 앱에서 합쳐 표시하고, 진행도는 `수집 수 / 공개 이야기 수`로 계산한다.

```json
{
  "items": [
    { "storyId": "jeongneung-01", "siteId": "jeongneung", "acquiredAt": "2026-11-20T14:03:11+09:00",
      "summary": { "exists": true, "updatedAt": "2026-11-20T14:03:11+09:00" } }
  ]
}
```

### 4.2 도감 상세 `GET /api/v1/collection/{storyId}`

```json
{
  "storyId": "jeongneung-01", "siteId": "jeongneung", "acquiredAt": "2026-11-20T14:03:11+09:00",
  "summary": {
    "text": "…", "updatedAt": "2026-11-20T14:03:11+09:00",
    "sources": [ { "sourceId": "src-jn-003", "title": "…", "url": "https://…" } ]
  }
}
```

요약이 없으면 `"summary": null`이고 앱은 “저장한 대화 요약이 없어요”를 보여 준다. 생성 호출은 하지 않는다. 다른 회원의 `storyId` 수집은 존재 여부를 드러내지 않도록 `404 COLL_NOT_FOUND`로 응답한다.

### 4.3 저장 `POST /api/v1/collection/saves`

```json
{
  "saveRequestId": "6f1c7f2e-…",
  "storyId": "jeongneung-01",
  "mode": "STORY_ONLY",
  "summaryPreviewId": null,
  "replaceConfirmed": false
}
```

- `mode`: `STORY_ONLY` (기본) 또는 `WITH_SUMMARY`. `WITH_SUMMARY`일 때만 `summaryPreviewId` 필수.
- `replaceConfirmed`: 기존 요약을 바꿀 때 사용자가 확인했으면 `true`.

| 결과 | HTTP | `result` | 뜻 |
|---|---|---|---|
| 새 수집 | 201 | `CREATED` | 수집 생성. `WITH_SUMMARY`면 요약도 저장. 획득 팝업 대상 |
| 기존 수집 | 200 | `ALREADY_COLLECTED` | 수집·획득일·기존 요약 변경 없음 (이야기만 재저장) |
| 요약 처음 저장 | 200 | `SUMMARY_SAVED` | 기존 수집에 요약 추가. 재청취 불필요 |
| 요약 교체 | 200 | `SUMMARY_REPLACED` | `replaceConfirmed: true`일 때만 |
| 같은 요청 재전송 | 처음과 같음 | 처음과 같음 + `"replayed": true` | DB 변경 없이 처음 결과를 그대로 돌려줌 |

| 오류 | HTTP | 코드 | 앱 처리 |
|---|---|---|---|
| 인증 없음·만료 | 401 | `AUTH_REQUIRED` | 로그인 필요 상태로 이동 (초안 유지) |
| 이메일 미인증·삭제 대기 | 403 | `AUTH_EMAIL_NOT_VERIFIED` / `AUTH_ACCOUNT_DELETING` | 연주 화면으로 안내 |
| 청취 자격 없음 | 403 | `COLL_NOT_ELIGIBLE` | 잠김 상태로 되돌림 |
| 이야기 없음 | 404 | `COLL_STORY_NOT_FOUND` | 오류 안내 · 목록 재조회 |
| 교체 확인 필요 | 409 | `COLL_REPLACE_CONFIRM_REQUIRED` | 교체확인 화면 |
| 같은 식별자·다른 내용 | 409 | `COLL_REQUEST_ID_REUSED` | 새 식별자로 다시 저장 (앱 버그로 기록) |
| 미리보기 무효 (신고·만료·다른 회원·다른 이야기) | 410 | `COLL_PREVIEW_INVALID` | 미리보기 폐기 · 이야기만 저장 또는 명시적 새 생성 안내 |
| 서버 오류 | 500 | `COLL_SAVE_FAILED` | 저장실패 · 같은 식별자로 재시도 |

### 4.4 서버 저장 순서 (한 트랜잭션)

1. 인증 판정 (연주 공통) → UID.
2. `save_requests`에 같은 `saveRequestId`가 있으면: 같은 UID·내용이면 저장된 결과를 `replayed: true`로 반환, 다르면 `COLL_REQUEST_ID_REUSED`.
3. 기존 수집이 없으면 청취 자격 확인 → 없으면 `COLL_NOT_ELIGIBLE`.
4. `WITH_SUMMARY`면 미리보기 검증 (민섭 계약: 본인·같은 이야기·만료 전·신고 접수된 답변 미포함) → 실패 시 `COLL_PREVIEW_INVALID`.
5. 기존 요약이 있고 `replaceConfirmed`가 아니면 `COLL_REPLACE_CONFIRM_REQUIRED`.
6. `collection` 삽입 (`ON CONFLICT DO NOTHING`, 획득일은 최초 값 유지) · 요약 삽입 또는 교체.
7. `save_requests`에 결과 기록 → 커밋.

SQLite에서는 `BEGIN IMMEDIATE`로 쓰기 잠금을 먼저 잡아 4번 검증과 신고 접수가 엇갈리지 않게 한다. 신고 접수도 같은 DB에서 쓰기 트랜잭션으로 처리한다는 전제다 (민섭·연주 합의 필요).

## 5. DB (제안 · 연주 공통 스키마와 합의)

```sql
CREATE TABLE collection (
  uid         TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
  story_id    TEXT NOT NULL REFERENCES stories(story_id),
  acquired_at TEXT NOT NULL,                -- ISO-8601, 최초 저장 시각, 이후 변경 안 함
  PRIMARY KEY (uid, story_id)
);

CREATE TABLE chat_summaries (               -- 기획안 15쪽 site_id 기준에서 이야기 기준 1개로 변경
  uid         TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
  story_id    TEXT NOT NULL REFERENCES stories(story_id),
  summary     TEXT NOT NULL,
  source_ids  TEXT NOT NULL,                -- JSON 배열, 검색 근거 ID
  preview_id  TEXT NOT NULL,                -- 어떤 미리보기로 저장했는지
  created_at  TEXT NOT NULL,
  updated_at  TEXT NOT NULL,
  PRIMARY KEY (uid, story_id),
  FOREIGN KEY (uid, story_id) REFERENCES collection(uid, story_id) ON DELETE CASCADE
);

CREATE TABLE save_requests (                -- 재전송 판별
  save_request_id TEXT PRIMARY KEY,
  uid             TEXT NOT NULL REFERENCES users(uid) ON DELETE CASCADE,
  request_hash    TEXT NOT NULL,            -- storyId·mode·previewId·replaceConfirmed 해시
  result_json     TEXT NOT NULL,
  created_at      TEXT NOT NULL
);
```

- 연결 설정: `foreign_keys=true`, `journal_mode=WAL`, `busy_timeout=5000` (10/29 SQLite 검증에서 외래키 기본값 꺼짐·WAL 없이 동시 쓰기 1,000건 중 966건 실패 확인).
- 회원 삭제 시 수집·요약·저장 요청 기록이 함께 삭제된다. 삭제 처리 순서·백업 보관은 AUTH-REL-01을 따른다.
- `save_requests` 보관 기간: 제안 7일 후 정리 (미확정).

## 6. 공통 상태 계약 (COLL-S1-03 · 제안)

여러 기능이 같은 “현재 문맥”을 보도록 앱 공통 상태를 하나 둔다. 각 주담당은 자기 필드만 바꾸고, 다른 필드는 읽기만 한다.

| 필드 | 뜻 | 쓰는 사람 |
|---|---|---|
| `contextId` | 장소·이야기 선택이 확정될 때마다 새로 만드는 ID. 이전 `contextId`로 온 응답·음성은 버린다 | 예림 (선택 확정) |
| `siteId`, `storyId` | 현재 장소·이야기 | 예림 |
| `onSite` | 현장 확인 결과 | 예림 |
| `playback` | `IDLE / PLAYING / PAUSED / ENDED` · `uniqueListenRatio` (0~1) | 원섭 |
| `eligible` | 수집 자격 (`uniqueListenRatio ≥ 0.8` 또는 기존 수집) | 원섭 판정 → 지훈 표시 |
| `chatSessionId`, `validAnswerIds` | 현재 세션과 신고되지 않은 유효 답변 | 민섭 |
| `auth` | `GUEST / SIGNED_IN_UNVERIFIED / SIGNED_IN` · `uid` | 연주 |
| `saveDraft` | 3장 저장 흐름 상태 · `saveRequestId` · `summaryPreviewId` | 지훈 |

| 이벤트 | 보내는 사람 | 받는 쪽 처리 |
|---|---|---|
| `contextChangeRequested(target)` | 예림 (장소 변경) · 민섭 (대화 종료) | 지훈이 저장·버림·취소 또는 “아직 저장할 수 없어요” 확인 → 결과를 `confirmed` / `cancelled`로 응답 |
| `contextChanged(contextId)` | 예림 | 원섭 재생 중단·초기화, 민섭 진행 요청 무시, 지훈 초안 폐기 |
| `authChanged(uid)` | 연주 | 다른 UID로 바뀌면 지훈 초안 폐기, 최초 로그인은 초안 유지 |
| `answerReported(answerId)` | 민섭 (접수 성공 시) | `validAnswerIds`에서 제외, 미저장 미리보기 무효 |

## 7. 화면 상태 (FE)

| 화면 | 상태 | 표시 |
|---|---|---|
| 도감 메인 | 비로그인 | 로그인 안내 (공개 장소 카드는 미수집으로 표시) |
| | 조회 중 / 조회 실패 | 로딩 / “도감을 불러오지 못했어요” + 다시 시도. 실패를 0건으로 표시하지 않음 |
| | 0건 · 일부 · 전체 | 진행도 `0~3 / 3`, 장소 카드 `0 / 1` 또는 `1 / 1` |
| | 미수집 카드 선택 | 장소 소개·현장 안내만 (재생 없음) |
| 도감 상세 | 요약 있음 / 없음 | 요약 카드 진입 / “저장한 대화 요약이 없어요” |
| | 공통 | 해설 재생 버튼·헤드폰 아이콘·재생 화면 진입 없음. 거리는 위치가 있을 때만 |
| 획득 팝업 | `CREATED` · 첫 응답 | 이야기 이미지·제목·검수된 짧은 소개·이야기꾼 · 도감에서 보기 · 계속 마실하기 |

Figma 지훈 파트(8:159, 8:457, 8:677)는 위 기준으로 수정한다: 필터 칩·레벨·희귀 배지 제거, 진행도 x/3, 다시 듣기 버튼 제거, 요약 없음 안내·저장 시트 추가.

## 8. 테스트 케이스 (인수 검증 연결)

| ID | 절차 | 기대 결과 | 기준 |
|---|---|---|---|
| T-COLL-01 | 현장 확인 → 해설 80% → 로그인 → 이야기만 저장 → 도감 조회 | `CREATED`, 요약 없음 안내, 요약 생성 API 호출 0회 | COLL01 |
| T-COLL-02 | 79%에서 저장 요청 (API 직접 호출 포함) | 버튼 비활성 · 서버 `COLL_NOT_ELIGIBLE` | COLL01, D11 |
| T-COLL-03 | AI 답변만 받고 저장 시도 | 저장 없음 · “아직 저장할 수 없어요” | COLL01 |
| T-COLL-04 | 같은 `saveRequestId`로 3번 전송 | 수집 1개 · 획득일 불변 · 2·3번째 `replayed: true` | COLL02 |
| T-COLL-05 | 저장 중 네트워크 끊기 → 재연결 | 결과확인에서 도감 조회 후 판정 · 팝업 없음 | COLL02, D03 |
| T-COLL-06 | 요약 있는 항목을 이야기만 재저장 | `ALREADY_COLLECTED` · 기존 요약 유지 | COLL02 |
| T-COLL-07 | 새 요약 → 교체확인 취소 / 교체 | 취소: 기존 유지 · 교체: `SUMMARY_REPLACED` | COLL02, D02 |
| T-COLL-08 | 미리보기 후 그 답변 신고 접수 → 저장 | `COLL_PREVIEW_INVALID` · 저장된 요약 변경 없음 | CHAT03, COLL01 |
| T-COLL-09 | 로그인 취소 / 다른 계정으로 로그인 | 취소: 저장 없음 · 다른 계정: 초안 폐기 | AUTH03, D03 |
| T-COLL-10 | 다른 회원 토큰으로 상세 조회 | `404 COLL_NOT_FOUND` | COLL03, AUTH04 |
| T-COLL-11 | 위치 권한 거부·현장 밖에서 도감 | 목록·상세·요약 정상 · 재생 진입 없음 | COLL03 |
| T-COLL-12 | 이메일 미인증 계정으로 저장·조회 | `AUTH_EMAIL_NOT_VERIFIED` | AUTH01, D06 |
| T-COLL-13 | 탈퇴 처리 후 DB 확인 | 수집·요약·저장 요청 0행 | AUTH04 |

## 9. 미확정·합의 필요

| 항목 | 질문 | 함께 정할 사람 |
|---|---|---|
| 청취 자격 검증 위치 | 서버가 등록된 전체 길이와 요청 구간 합집합의 80%를 검증한다. 아래 계약으로 확정 | 민섭·연주 |
| 고유 청취율 계산 | 실제 재생 구간 합집합 기준. 추가 이야기 전환은 같은 수집 세션을 유지한다(D11) | 민섭·원섭 |
| 현장 확인과 위치 거부 | MAP-S1-03대로 위치 거부 시 해설이 잠기면 수집도 불가가 맞는지 (기획안 “수동 시작”과 표현 차이) | 예림·민섭 |
| 미리보기 계약 | `previewId` 만료 시간, 포함 답변 ID 목록, 신고와 저장의 순서 보장 | 민섭 |
| 스키마 | `chat_summaries`를 이야기 기준 1개로 바꾸는 것, `save_requests` 추가와 보관 기간 | 연주 |
| 경로·오류 형식 | `/api/v1` 접두사와 오류 응답 공통 형식 | 연주·민섭 |


## 장소 전체 이야기 청취 계약 (2026-11-09)

- 정릉 수집 대상은 `JEONGNEUNG-01` 하나다. 기본 해설과 추가 이야기 6편을 순서대로 이어 붙인 논리 타임라인의 길이는 **1,058,720ms**, 최초 수집 경계는 **846,976ms**다. 기본 해설만 완주하거나 반복해도 최초 수집할 수 없다.
- 기존 요청 형태 `listening: {durationMs, segments}`를 유지한다. `durationMs`는 현재 음원 길이가 아닌 묶음 전체 길이이며, 각 구간에는 해당 음원의 등록 `offsetMs`를 더한다. 서로 다른 음원의 동일 재생 위치는 별도 구간으로 계산한다. 서버는 등록 전체 길이와 일치하지 않는 정릉 최초 수집 요청을 거절한다.
- 앱 `frontend/app/src/main/assets/collection/jeongneung-listening-bundle.json`과 서버 `backend/src/main/resources/collection/jeongneung-listening-bundle.json`의 버전·길이·오프셋·음원 해시는 일치해야 한다. 음원 변경 시 `python3 frontend/narration/build_listening_bundle.py --write`로 함께 갱신하고 `--check`로 확인한다.
- 단일 음원의 플레이어 진행률과 도감 합산 청취율은 분리한다. 같은 장소의 음원 전환은 기록을 보존하되 전환 경계·탐색·반복으로 미청취 구간을 채우지 않는다. 다른 계정·새 세션·메타데이터 버전으로 바뀌면 기존 미저장 기록을 재해석하지 않는다.
- 기존 수집과 요약은 유지한다. DB 변경은 필요하지 않다. 앱·서버를 함께 반영해야 하며 이전 앱의 기본 해설 길이 기반 최초 저장 요청은 `COLL_NOT_ELIGIBLE`이 된다. 이 검증은 클라이언트가 보고한 구간의 정합성 검사이며 실제 청취를 위조할 수 없다는 보장은 아니다.
- 경계 검증: 기본 해설 완주만으로 미충족, 반복·탐색 미증가, 음원 전환 누적, 846,975ms 거절·846,976ms 허용, 기존 수집 재저장 유지.

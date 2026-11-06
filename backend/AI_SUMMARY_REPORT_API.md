# 대화 요약 미리보기·신고 연결 계약

기준: PRD CHAT03·CHAT04, 공통 D01·D03·D05, COLL01·COLL02. 이 문서는 구현된 서버 계약이다. 도감의 `WITH_SUMMARY` 저장·교체 UI와 저장 요청 멱등성은 도감 담당이 아래 검증 함수를 연결한다. 이 API의 성공만으로 도감 저장 완료를 표시하지 않는다.

## 구현 범위와 연결 순서

| 서버에서 제공 | 앱·도감에서 이어서 연결 |
|---|---|
| 요약 생성·재조회, 회원 권한·일 5회·분당 공유 한도 | 사용자가 체크한 뒤 호출, 미리보기·이야기만 저장·교체 확인 |
| 저장 직전 소유권·이야기·세션·만료·신고 검증 + 쓰기 트랜잭션 | `AiSummaryBridge.commit` 안에서 청취 자격·교체 확인·도감/요약 저장·저장 요청 결과 기록 |
| 익명/회원 본인 답변 신고, 중복 방지, 출처 스냅샷·90일 파기 | 신고 시트·성공 표시·실패 재접수·무효 미리보기 폐기 |
| 새 요약 출처 스냅샷 조회 + 기존 청크 ID 요약 조회 호환 | 최종 저장 시 본문과 출처 스냅샷을 함께 기록 |

1. 현재 이야기의 질문 결과를 앱이 표시할 수 있으면 기존 질문 API의 receipt를 완료한다.
2. 기본값은 이야기만 저장이다. 사용자가 요약을 명시 선택할 때만 미리보기 생성 API를 호출한다.
3. 미리보기를 표시한다. 해제·취소는 저장하지 않는다. 성공 생성 한도는 돌려주지 않는다.
4. 도감 저장 API는 텍스트·출처를 클라이언트에서 받지 않고 `summaryPreviewId`로 서버 미리보기를 가져와 저장한다.
5. 미리보기 무효/생성 실패/한도 초과 시 이야기만 저장 또는 사용자가 고르는 새 생성으로 돌아간다. 자동 재생성하지 않는다.

## 요약 방식과 한도

첫 버전은 `VERIFIED_FACT_EXTRACT_V1`이다. 서버가 receipt를 완료한 현재 세션의 정상·부분 답변에서 **최근 답변 우선으로 중복 없는 근거 문장 최대 3개를 그대로 발췌**한다. 부분 답변의 확인 불가 문장, 질문에 담긴 주장, 신고 접수된 답변, 근거 부족·거절·명확화·실패 결과는 제외한다. 실제 포함 문장에 연결된 출처만 합쳐 반환한다. 대화 전체를 새 문장으로 재구성하는 생성형 요약은 구현하지 않았다. 근거 ID 검증은 문장과 근거의 의미 일치까지 보장하지 않으므로, 잘못된 기존 답변은 발췌에도 이어질 수 있다. 기존 RAG 사실 검수·품질 평가와 별개로 정확도를 보증하지 않는다.

외부 AI·임베딩을 추가 호출하지 않으므로 이 단계의 공급자 비용·월 외부 생성 시도는 0회다. 요약 생성 성공은 방식과 무관하게 한국 시간 기준 회원별 5회/일로 집계한다. 질문과 요약의 요청 한도는 합쳐 분당 3회이며 질문 생성 중에는 요약을 만들지 않는다. 같은 생성 요청의 재전송은 재생성·중복 차감하지 않는다. 새 요청 ID는 사용자의 명시적 새 생성에만 사용한다.

요약 본문은 메모리에만 있고 미리보기 ID는 서버가 발급한다. 생성 시각부터 최대 30분, 세션 30분 미사용·세션 종료·포함 답변 신고 접수·주체 삭제·콘텐츠 버전 불일치 중 먼저 발생하는 시점에 무효다. 조회로 30분 만료를 연장하지 않는다. 재시작 후 복구하지 않으며 생성 요청 메타데이터만 24시간 유지한다. 메타데이터에는 질문·답변·요약 원문을 넣지 않는다.

## HTTP 계약

모든 경로는 `/api/v1/ai` 아래다. `Authorization: Bearer <Firebase ID 토큰>`이 필요하다. 생성·조회는 등록 회원이며 이메일 인증 등 공통 회원 판정을 통과해야 한다. 신고는 검증된 익명 UID도 허용한다. UID는 요청 본문에 넣지 않는다. 요약·신고에는 새 위치를 전송하지 않는다.

### POST /summary-previews

```json
{
  "clientRequestId": "10000000-0000-4000-8000-000000000001",
  "contextId": "10000000-0000-4000-8000-000000000002",
  "chatSessionId": "10000000-0000-4000-8000-000000000003",
  "siteId": "JEONGNEUNG",
  "storyId": "JEONGNEUNG-01"
}
```

실제 질문에 사용한 context/session/site/story를 그대로 보낸다. 위 식별자는 형식 예시다. `answerIds`·본문·출처를 앱에서 제출하지 않는다. 서버가 현재 세션의 유효 답변을 선택한다.

성공 `200`:

```json
{
  "previewId": "10000000-0000-4000-8000-000000000004",
  "contextId": "10000000-0000-4000-8000-000000000002",
  "chatSessionId": "10000000-0000-4000-8000-000000000003",
  "siteId": "JEONGNEUNG",
  "storyId": "JEONGNEUNG-01",
  "text": "검증된 답변에서 발췌한 근거 문장",
  "sources": [{"sourceId":"source-example","chunkIds":["chunk-example"],"title":"자료 제목","publisher":"발행 기관","url":"https://example.org/source","evidence":"검수 근거 발췌"}],
  "answerIds": ["10000000-0000-4000-8000-000000000005"],
  "contentVersion": "운영자가 지정한 콘텐츠 버전",
  "expiresAt": "2026-11-06T09:30:00.000Z",
  "strategy": "VERIFIED_FACT_EXTRACT_V1"
}
```

`GET /summary-previews/{previewId}`는 같은 응답을 반환한다. GET 성공은 이후 최종 저장의 유효성을 보장하지 않는다. 반드시 저장 트랜잭션 안에서 다시 검증한다.

### POST /reports

```json
{
  "clientReportId": "20000000-0000-4000-8000-000000000001",
  "answerId": "10000000-0000-4000-8000-000000000005",
  "reason": "wrong_fact",
  "detail": "선택 입력, 500자 이하"
}
```

`reason`: `wrong_fact` 역사적 사실 오류 / `no_source` 출처 문제 / `inappropriate` 부적절한 내용 / `etc` 기타. `detail`은 생략/null 가능하며 제공하면 비어 있지 않은 500자 이하 문자열이다.

성공 `200`: `reportId`, `answerId`, `state: RECEIVED`, `replayed`, `reviewDueAt`, `purgeAt`. 동일 UID·clientReportId·내용의 재전송은 같은 신고 결과와 `replayed: true`를 반환한다. 같은 ID로 내용을 바꾸면 409다. 이미 신고한 답변을 새 ID로 다시 접수하면 409 `AI_ANSWER_ALREADY_REPORTED`다.

서버는 본인에게 전달 완료된 답변을 찾아 접수하며 본문·출처를 앱에서 받지 않는다. 신고 답변·검증 출처·사유만 90일 보관하고 질문 원문은 새로 보관하지 않는다. 익명도 `principal_uid`로 소유권을 보존하며 가짜 회원을 만들지 않는다. 동일 UID의 회원 전환 후 회원 삭제 시 연결 신고가 함께 삭제된다. 익명 주체 삭제도 `ai_principals` 삭제 시 CASCADE 대상이며, 계정 삭제 접수·외부 Firebase 삭제·백업 복원 절차는 기존 인증 운영 범위다.

접수 트랜잭션이 성공한 뒤에만 문맥·새 요약에서 제외하고 해당 답변을 포함한 미저장 미리보기를 폐기한다. 이미 저장된 요약은 변경하지 않는다. `reviewDueAt`은 3일 내 검토 기한이며 자동 검토 완료를 뜻하지 않는다. 담당자는 검수 자료와 대조해 기존 `reports.status/handled_at`과 처리 기록을 관리한다. 사용자용 신고 현황 API는 추가하지 않았다.

### 오류·앱 처리

AI 경로는 기존과 같이 `{ "requestId": null, "error": { "code", "message", "retryable", "retryAt" } }`를 사용한다. 인증 오류도 HTTP 상태를 보존하며 500으로 바꾸지 않는다.

| HTTP | 코드 | 처리 |
|---|---|---|
| 401/403 | 공통 AUTH 코드 | 익명 재연결 또는 회원 로그인·등록·메일 인증, 삭제 대기 차단 |
| 409 | AI_CONTEXT_UNAVAILABLE | 다른 UID로 이전 대화를 인계하지 말고 이야기만 저장 |
| 409 | AI_SUMMARY_NO_VALID_ANSWERS | 요약 선택 비활성·이야기만 저장 |
| 409 | AI_REQUEST_IN_PROGRESS | 현재 질문 처리 종료 후 사용자 재선택 |
| 409 | AI_REQUEST_ID_REUSED | 같은 요청 ID로 내용을 변경하지 않음 |
| 409 | AI_ANSWER_ALREADY_REPORTED | 기존 신고 표시 유지, 추가 접수 없음 |
| 410 | AI_SUMMARY_PREVIEW_INVALID | 미리보기 폐기·이야기만 저장 또는 명시적 새 생성 |
| 429 | AI_SUMMARY_DAILY_LIMIT / AI_RATE_LIMIT | retryAt 안내·이야기만 저장 유지 |
| 404 | AI_ANSWER_NOT_FOUND | 타인/미수신/종료된 답변은 접수 불가 |
| 400 | AI_INVALID_REPORT / AI_INVALID_QUESTION | 입력·형식 수정 |
| 500 | AI_PROVIDER_FAILED | 실패 안내, 동일 요청 ID로 수동 재접수/결과 조회 |

## 도감 서버 연결: AiSummaryBridge

`WITH_SUMMARY` 저장을 여는 도감 담당은 다음을 한 번에 연결한다. 현재 `CollectionService`는 아직 이 모드를 거절한다. 이 PR이 최종 저장 구현까지 끝냈다는 뜻이 아니다.

- **트랜잭션을 열기 전에** `AiSummaryBridge.commit(uid, storyId, previewId, replayLookup, write)`를 호출한다. 호출부에 `@Transactional`을 붙이거나 먼저 DB 트랜잭션을 잡지 않는다.
- bridge가 질문/신고와 같은 잠금 아래 DB 트랜잭션을 시작한다. `replayLookup`은 UID·saveRequestId와 정확한 요청 해시를 확인해 **이미 커밋된 동일 저장**만 `Optional.of(result)`로 돌려준다. 내용 불일치는 `COLL_REQUEST_ID_REUSED`, 기록 없음은 `Optional.empty()`다. 소비된 미리보기를 재검증하기 전에 재전송을 판별하므로 동시 중복도 같은 결과로 복구할 수 있다.
- 새 저장이면 bridge가 본인·이야기·세션·만료·신고·현재 콘텐츠 버전을 검사한다. 타인 미리보기는 존재 여부를 구분하지 않고 `AiSummaryBridge.InvalidPreview`다. 도감 HTTP에서 410 `COLL_PREVIEW_INVALID`로 변환한다.
- `write(preview)` 안에서 도감 청취 자격, 기존 요약 교체 확인, 수집 삽입/요약 UPSERT와 저장 요청 결과 기록을 처리한다. 네트워크 호출은 하지 않는다. 쓰기 실패·롤백이면 미리보기를 소비하지 않는다. 커밋에 성공한 새 저장만 소비한다.
- 저장과 신고가 경합하면 같은 잠금 순서로 처리한다. 저장이 먼저 커밋되면 저장 요약 유지, 신고가 먼저 커밋되면 이후 저장 거절이다. 이 보장은 기존 `AiStoreLock`이 강제하는 **단일 서버 JVM·한 SQLite DB** 구성에 적용한다. 여러 서버 인스턴스로 확대할 때는 DB 기반 잠금·미리보기 저장을 새로 설계한다.

콜백에서 저장할 값:

| chat_summaries 컬럼 | 서버 미리보기 값 |
|---|---|
| uid / story_id | 인증 회원 UID / preview.storyId() |
| summary | preview.text() |
| source_ids | preview.sources()의 **sourceId** 목록 JSON |
| sources_json | preview.sources() 전체 JSON |
| preview_id | preview.previewId() |

`sourceId`는 manifest의 출처 ID이며 `chunkId`와 다르다. 새 요약은 V6의 `sources_json`을 함께 저장한다. 도감 조회는 스냅샷의 제목·원문 링크를 사용한다. 기존 `sources_json=[]`인 요약만 예전 `rag_chunks` 조회와 호환한다. 클라이언트가 보낸 요약 본문·출처 JSON으로 대체하지 않는다.

이야기 ID를 임의 변환하지 않는다. 내부 실험용 `integration-jeongneung-01`은 도감 `JEONGNEUNG-01`로 저장할 수 없다. 앱·stories·manifest·worker가 같은 이야기 ID와 콘텐츠 버전을 쓰는 콘텐츠 패키지를 대상으로 연결한다. 운영 콘텐츠 승인 전에는 승인 플래그를 켜지 않으며, 다른 장소/내부 이야기의 미리보기를 운영 이야기로 연결하지 않는다.

## 검증 범위

- 자동 검증: 전달 전 제외, 부분 답변의 제한 문장 제외, 선택한 문장만의 출처, 중복 생성 1회 집계, 권한·소유권·세션/만료·일/분당 한도, 신고 실패/성공·중복·90일/24시간 정리, DB 쓰기 롤백, 저장-신고 경합과 재전송.
- 실제 Firebase 익명 신고와 실제 공급자 답변 연결은 별도 실행 결과로 기록한다. 합성 회원 테스트를 실제 회원 앱 완료로 보고하지 않는다.
- 도감 WITH_SUMMARY·교체/취소 UI, 회원으로 실제 앱 저장·재조회, 계정 삭제 요청부터 Firebase/백업까지의 전체 흐름은 각 담당의 후속 통합 검증이다. 검증/미리보기 API 통과와 구분한다.

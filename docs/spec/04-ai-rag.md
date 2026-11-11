# 도깨비마실 AI·RAG 상세 명세

[기능 PRD](../prd/04-ai-rag.md) · [자료 인수](../handoffs/ai-data-intake.md) · [원섭 API 연동](../handoffs/ai-api-wonseop.md) · [민섭 개발 계획](../planning/ai-development-plan.md)

문서 v0.4 · 2026-11-03. **질문 API 계약 v0.1.0과 설치형 worker는 구현됐으며, 공통 Firebase 인증·실제 이야기/현장 설정·앱/음성 통합은 미완료다.** 문서 버전과 API 계약 버전은 다르다. 구현 기준은 [PR #12](https://github.com/Doggabimasil/doggabimasil-monorepo/pull/12)가 반영된 `ai-develop`의 `ac01413`이다. `main` 반영·배포·출시 완료를 뜻하지 않는다. 제품 정책은 PRD, 현재 공개 필드와 HTTP 계약은 아래 구현 문서를 따른다.

- [질문 API·상태·오류 계약](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ac0141309071c31c980bb51e1501a8fe47a0078d/backend/API.md)
- [공개 OpenAPI](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ac0141309071c31c980bb51e1501a8fe47a0078d/backend/src/main/resources/static/openapi/ai-api.json)
- [서버·worker 연결 계약](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ac0141309071c31c980bb51e1501a8fe47a0078d/ai/INTEGRATION.md)


2026-11-04 정책 변경: 비회원 AI 질문·신고 허용, UID별 질문 한도 및 개인 저장 권한은 [비회원 AI 접근·한도 설계](07-guest-ai-access.md)를 따른다. 아래 기존 API 구현 기록은 익명 토큰 경로가 구현됐다는 뜻이 아니다.

## 1. 구현 책임과 범위

| 책임 | 제공 결과 | 제외·연결 |
|---|---|---|
| 예림 | 역사 자료·출처·해설 구성안·미확인 목록 | 해설 구성안은 완성 대본이 아님 |
| 민섭 | RAG 자료·답변 근거 검수, 검색·RAG, 질문/글자/출처/상태 API와 검증 | 기본 해설 완성 대본·음원 제작과 구분 |
| 원섭 | 기본 해설 완성 대본 초안·사실/출처 검수·음성 제작, 질문 API 앱 연결, 정상/부분 답변의 음성 생성·재생 | 서버 음성·공통 인증·키·비용 체계와 합의. 앱에 공급자 비밀키 배포 금지 |
| 연주 | 공통 토큰 검증·UID·회원 상태·DB 마이그레이션 조율 | AI 전용 회원·인증 저장소를 새로 만들지 않음 |
| 지훈 | 공통 앱 상태·저장·도감과 요약 소비 | 신고·요약·저장 통합은 8절의 후속 구현 |

현재 구현은 정릉의 **독립 글자 질문 → 근거 답변/출처 또는 보류 → 앱 receipt**다. 기본 해설 대본·음원은 질문 RAG와 별도이며, 원섭의 해설 사실 검수를 민섭의 RAG 자료·답변 검증 전체 이관으로 해석하지 않는다. 최근 문맥·신고·요약은 PRD 요구를 유지하지만 현재 완료 범위로 쓰지 않는다.

## 2. 현재 구현과 실제 연결 조건

| 항목 | 확인된 구현 | 남은 연결 |
|---|---|---|
| 서버 | Java 17·Spring Boot·Spring JDBC·Flyway·SQLite, 질문 API·process gateway | Firebase verifier, 환경별 주소/TLS·영구 DB |
| RAG | 설치형 `ai/` 패키지·고정 `worker_entry.py`·읽기 전용 색인 | 사용 조건·공개 승인을 확인한 콘텐츠와 실제 story 매핑 |
| 장소·이야기 | 서버의 JEONGNEUNG / UIREUNG / SIMWOOJANG, 현재 RAG는 정릉만 지원 | 실제 stories.story_id와 manifest의 site/story 관계 |
| 현장 | 새 질문의 좌표·측정 시각·정확도 일시 서버 검사 | 기본 해설 D10과 같은 실제 허용 지점·반경·신선도·정확도 확정 |
| 인증 기본값 | 미연결 시 AUTH_VERIFIER_NOT_CONFIGURED로 차단 | 검증된 UID·emailVerified·회원 상태 연결 |
| 개발 데모 | 명시 활성화·24자 이상 테스트 토큰·loopback 바인딩 모두 요구 | 합성 인증/위치/story를 실제 앱 통합으로 해석하지 않음 |

기본 프로필은 가짜 인증을 쓰지 않는다. `ai-demo`는 `127.0.0.1/::1`만 허용하며 실물 Android 접속 주소·실제 현장 판정을 제공하지 않는다. sites의 임시 중심 좌표를 관람 허용 지점으로 자동 채택하지 않는다.

V1·V2는 수정하지 않고 V3에 원문 없는 요청·일 사용량·월 비용 시도·호출 사용량 테이블을 추가했다. 연주의 다른 migration과 번호·내용을 통합 전에 조율한다. 공용 source/권리 DB 설계를 확정한 것은 아니며 현재 출처 표시는 버전이 고정된 evidence manifest를 쓴다.

## 3. 자료에서 해설·RAG로 이어지는 처리

1. **인수:** [자료 인수 기준](../handoffs/ai-data-intake.md)에 따라 기존 JSON을 우선 보존한다. document/source/site ID·출처 연결·별도 평가 자료를 유지하고 CSV 전면 재작성을 요구하지 않는다. 원본의 소문자 장소 ID를 지우지 않고 서버 ID와 명시적 매핑을 만든다. 정릉은 JEONGNEUNG, 의릉은 UIREUNG, 심우장은 SIMWOOJANG이며 실제 source 값과 매핑을 검증한다.
2. **검수:** 사실·원문 위치·인용·재구성·충돌·사용 조건을 확인한다. RAG 실험 허용, 역사 전문가 검수, 운영 공개 승인을 구분한다. 미확인 필드를 임의 보완하지 않는다.
3. **기준본:** 장소·자료·검수 버전을 고정하고 대본·RAG·평가가 같은 근거를 참조하게 한다. 평가 기대 답변을 생성 답변에 맞춰 바꾸지 않는다.
4. **분리 제작:** 기본 해설은 듣기 좋은 대본·출처·음원으로, 검색 자료는 주장과 근거 위치를 보존해 구성한다. 완성 대본만 유일한 검색 근거로 쓰지 않는다.
5. **색인:** 최초의 약 300~500자·50자 중첩은 분할 실험 제안이었다. **현재 승인된 정릉 실험 snapshot은 37개 검수 요약 문서의 본문 전체를 문서당 1개 chunk로 저장**하고 현재 장소 코사인 Top 4를 검색한다. 이 구현 기록을 모든 후속 수령 자료의 분할 정책으로 확대하거나 초기 인수 계획 전체가 변경된 것으로 쓰지 않는다. 분할 변경은 별도 버전·검색/답변 검증으로 관리한다.
6. **검증:** 검색 Recall@4, 출처 ID/소유권, 본문의 정확성·필수 요소 충족을 각각 판정한다. 검수 anchor에서만 제목·기관·URL·근거 구절을 채운다.
7. **공개:** 새 자료·색인·모델/설정 버전을 검증·승인한 뒤 활성화한다. 생성 중인 색인이나 미검수 자료로 정상 버전을 덮어쓰지 않는다.

현재 생성은 주 공급자 OpenAI `gpt-6-luna`(Responses API, `store=false`, 추론 none), 대체 공급자 Gemini `gemini-3.5-flash-lite`(temperature 0)이며, 임베딩은 `gemini-embedding-2`·768차원·float32 little-endian이다. 질문 정리 1회 → 질의 임베딩 최대 1회 → 답변 생성 최대 1회로 생성 상한은 총 2회다. 문서는 제목·본문 형식, 질의는 `task: question answering | query: …` 형식이다. Top 4·전체 15초·자동 재시도 없음은 유지한다. 공급자 대체(`RAG_GENERATION_FALLBACK`)를 켜면 주 공급자의 429·5xx·시간 초과·연결 실패에만 각 생성 단계를 다른 공급자로 1회 바꾼다(우선 호출 계획 3초·답변 8초, 대체 여유 5초). 서버 회로 차단기는 연속 장애 3회(30초)·429(60초) 동안 대체 공급자를 먼저 쓰게 한다. 질의 임베딩이 실패하면 hybrid 경로는 같은 색인의 BM25로 이어 간다. 서버 전체 접수 한도 초과는 `429 AI_PROVIDER_BUSY`다.

현재 자료는 실험 승인 상태이며 이용 조건·출시 승인이 끝난 운영 콘텐츠가 아니다. `RAG_ALLOW_UNAPPROVED_CONTENT=true`는 명시적 내부 개발 override일 뿐 승인 값을 바꾸지 않는다. 일반 Spring 프로필의 manifest 승인 조건은 Python override로 풀리지 않는다. 전체 원본·평가 풀·개인 수령본을 Git에 자동 포함하지 않는다.

## 4. 질문 처리·문맥·출력 검증

- 토큰·회원 상태와 장소/이야기 관계를 확인한다. 동일 UID·clientRequestId의 기존 작업은 fingerprint를 대조해 반환하고, 새 작업만 현장·문맥·동시성·분당/일/월 한도를 검사한다.
- 질문은 Unicode 공백을 한 칸으로 정리하고 앞뒤를 제거한 뒤 **1~500 코드 포인트**다. 제어문자를 거부하고 HTTP 본문은 16KiB로 제한한다. 앱도 같은 의미로 검증한다.
- recentTurns는 서버 발행 answerId 참조 최대 3개다. 서버에는 본인·동일 site/story/context/session·수신 완료·신고 제외·최근 질문 합계 1,500자 검사가 있다. **현재 설치형 RAG는 문맥 미지원**이므로 `AI_RAG_SUPPORTS_CONTEXT=false`, `recentTurns=[]`를 유지하고 비어 있지 않으면 생성 전 AI_CONTEXT_UNAVAILABLE로 거부한다. PRD 후속 질문 요구를 완료 처리하거나 삭제하지 않는다.
- 결과는 ANSWERED / PARTIAL / INSUFFICIENT_EVIDENCE / REFUSED / NEEDS_CLARIFICATION이다. 형식·근거 연결 실패를 자료 부족으로 감추지 않고 FAILED로 처리한다.
- 정상·부분은 최대 3문장과 출처를 제공한다. 미지원 내용은 분리하고 역사 사실로 요약하지 않는다. 전승 인용 문장은 전해지는 이야기임을 밝혀야 한다. 구조·ID 검증 성공은 역사 정확성·필수 내용 충족을 보장하지 않는다.
- 정상·부분만 voiceEligible=true다. 보류·거절·명확화는 글자만 표시한다. 음성 시작/재개 때 현장·전면 화면·현재 이야기·단일 재생을 다시 확인하며 글자 표시·receipt는 음성 성공을 기다리지 않는다.
- 위치 원문은 새 질문 판정 후 폐기하고 DB·진단 로그·trace·RAG 입력에 저장/전달하지 않는다. 조회·receipt·취소에 새 위치 전송을 요구하지 않는다.

## 5. 질문 API 계약 v0.1.0

### 공통 규칙과 구현 경로

접두사는 `/api/v1/ai`다. 현재 회원 중심 구현의 요청은 `Authorization: Bearer <Firebase ID token>`, JSON, UTC 시각과 UUID를 사용한다. UID는 토큰 검증 결과로 얻고 본문에서 받지 않는다. `contextId`는 현재 장소/이야기의 문맥 세대, `chatSessionId`는 세션, `clientRequestId`는 앱 작업, `requestId`는 서버 작업, `answerId`는 결과다. 새 질문도 현재 context/session을 유지하고 새 clientRequestId를 쓴다. 동일 작업의 응답 유실 확인에는 기존 clientRequestId를 유지한다.

| 메서드·경로 | 요청·결과 | 상태 |
|---|---|---|
| POST /questions | 새 질문 또는 같은 작업 재전송 → HTTP 202 View | 구현 |
| GET /questions/{requestId} | 본인 작업의 처리·결과·실패 조회 → View | 구현 |
| POST /questions/{requestId}/receipts | deliveryId → 수신 완료·차감 확정 View | 구현 |
| POST /questions/{requestId}/cancel | 빈 본문 → 완료 전 취소 또는 이미 확정된 상태 | 구현 |
| POST /sessions/{chatSessionId}/close | 빈 본문 → 세션 원문 폐기, {"state":"CLOSED"} | 구현 |

비스트리밍 폴링 방식이다. 최초 500ms는 앱 연결 실험값이며 지연 보장이 아니다. 폴링·탭 복귀·음성 준비로 앱 최초 전송부터의 15초를 연장하지 않는다.

### 질문 요청 예시

```json
{
  "clientRequestId": "11111111-1111-4111-8111-111111111111",
  "contextId": "22222222-2222-4222-8222-222222222222",
  "chatSessionId": "33333333-3333-4333-8333-333333333333",
  "siteId": "JEONGNEUNG",
  "storyId": "demo-jeongneung-story",
  "question": "연동 확인을 위한 합성 질문이에요.",
  "presence": {
    "latitude": 37.0,
    "longitude": 127.0,
    "accuracyMeters": 10,
    "measuredAt": "2026-11-04T00:00:00.000Z"
  },
  "recentTurns": []
}
```

이것은 ai-demo 내장 fixture 모드의 합성 story·좌표·시각이며 실제 이야기·현장 데이터가 아니다. 설치형 worker의 실제 story 설정에 이 값을 복사하지 않는다. 호출 때 UUID·시각을 준비하고 실제 환경에서는 공급된 story·현장 측정값을 쓴다. 이전 presenceProof 제안은 구현 계약이 아니다. 새 질문에 presence의 좌표·측정 시각·정확도를 일시 전송해 서버가 D10과 같은 허용 지점·거리·신선도·정확도를 추가 검사한다. 임의 onSite=true나 문자열 proof를 받지 않는다.

수동 재시도는 같은 질문·site/story·context/session을 유지하고 새 clientRequestId와 최초 실패 requestId인 retryOfRequestId를 보낸다. 최초 작업당 최대 1회이며 재시도의 재시도는 거부한다. 위치는 fingerprint에서 제외하며 동일 작업 재전송은 새 위치 검사 없이 반환한다. 새 재시도에는 현재 현장·한도 검사를 다시 적용한다.

### 공개 응답 View

[합성 JSON fixture](../handoffs/fixtures/ai-question-results.json)는 UI 준비용이며 실제 서버 실행·역사 사실·유효한 현재 시각의 증거가 아니다.

| 필드 | 의미 |
|---|---|
| requestId / contextId / chatSessionId / siteId / storyId | 작업과 현재 문맥 식별자 |
| state | PROCESSING / DELIVERY_PENDING / COMPLETED / FAILED / CANCELLED / TIMED_OUT / RESULT_UNAVAILABLE |
| result | answerId·status·text·sources·voiceEligible·summaryEligible·contentVersion, 미해당 시 null |
| deliveryId | 발행한 수신 확인 ID, 미발행 시 null |
| questionCharge | PENDING / CHARGED / NOT_CHARGED |
| deadlineAt | 서버 작업의 UTC 마감. 앱 최초 전송 기한을 연장하지 않음 |
| error | code·message·retryable·retryAt, 없으면 null |

작업 생성 후 이 View 필드를 항상 반환한다. sources는 sourceId/chunkIds/title/publisher/url/evidence이며 현재 장소·이야기의 검색된 최대 4개 chunk와 anchor만 수용한다. 표시 정보는 동일 contentVersion의 manifest에서 채운다. 공개 응답에 audioUrl·음성 바이너리·공급자 키·내부 prompt/usage를 넣지 않는다. summaryEligible은 후보 속성이며 요약 API 구현 완료를 뜻하지 않는다.

| result.status | sources | receipt 뒤 질문 차감 | 음성/요약 후보 |
|---|---|---|---|
| ANSWERED / PARTIAL | 유효 근거 1개 이상 | 1회 | true. 요약은 근거 사실만 |
| INSUFFICIENT_EVIDENCE | [] | 1회 | false |
| REFUSED / NEEDS_CLARIFICATION | [] | 0회 | false |

### 상태·수신·취소

생성만 성공하면 DELIVERY_PENDING/PENDING이다. 현재 문맥에서 글자·출처를 최초 기한 내 수신해 표시할 수 있을 때 `{"deliveryId":"…"}`로 receipt를 보내 COMPLETED와 차감을 확정한다. 실제 읽음·음성 성공은 요구하지 않는다. 같은 receipt는 중복 차감하지 않으며 COMPLETED 뒤 취소는 소급 환원하지 않는다.

PROCESSING/FAILED/CANCELLED/TIMED_OUT/RESULT_UNAVAILABLE은 result=null이다. 취소·시간 초과가 먼저 확정되면 늦은 생성·receipt가 유효 결과로 복원하지 않는다. receipt 전 재시작으로 결과를 잃으면 RESULT_UNAVAILABLE/NOT_CHARGED다. 완료 후에는 COMPLETED·기존 차감을 유지하며 원문 만료 시 result=null과 AI_COMPLETED_RESULT_EXPIRED로 복구 불가를 안내하고 재생성하지 않는다.

### 오류

작업 생성 전 거절은 해당 HTTP 상태와 `{"requestId":null,"error":{…}}`, 생성 후 실패는 HTTP 200 GET View의 state/error로 반환한다. retryable·retryAt을 확인한 수동 재시도만 허용한다.

| HTTP·상황 | 오류 코드 | 처리 |
|---|---|---|
| 400 입력/문맥 | AI_INVALID_QUESTION / AI_CONTEXT_MISMATCH / AI_CONTEXT_UNAVAILABLE | 입력·문맥 확인, 생성 전 차단 |
| 401/403 인증 | AUTH_REQUIRED / AUTH_EMAIL_NOT_VERIFIED / AUTH_ACCOUNT_DELETING / AUTH_MEMBER_REQUIRED | 공통 인증·회원 확인 |
| 403 현장 | AI_NOT_ON_SITE / AI_PRESENCE_UNVERIFIED | 현장 밖·확인 불가 구분 |
| 404 작업 | AI_REQUEST_NOT_FOUND | 타인/없는 작업 구분 없이 거절 |
| 409 중복/재시도 | AI_REQUEST_ID_REUSED / AI_REQUEST_IN_PROGRESS / AI_RETRY_EXHAUSTED / AI_INVALID_RECEIPT | 기존 작업 확인, 자동 새 생성 금지 |
| 413 입력 | AI_BODY_TOO_LARGE | 본문 크기 확인 |
| 429 한도 | AI_RATE_LIMIT / AI_DAILY_LIMIT / AI_MONTHLY_LIMIT | retryAt 안내, 해설·도감 유지 |
| 503 준비 미완료 | AUTH_VERIFIER_NOT_CONFIGURED / AUTH_VERIFIER_UNAVAILABLE / AI_NOT_CONFIGURED / AI_CONTENT_NOT_READY / AI_PRESENCE_NOT_CONFIGURED | 실제 인증·설정 준비 후 연결 |
| 생성 후 실패/종료 | AI_SOURCE_VALIDATION_FAILED / AI_PROVIDER_FAILED / AI_SERVER_BUSY / AI_TIMEOUT / AI_RESULT_UNAVAILABLE | result=null·미차감, 자격 확인 후 수동 1회 |
| 완료 원문 만료 | AI_COMPLETED_RESULT_EXPIRED | 완료·기존 차감 유지, 재생성 불가 |

## 6. 기한·차감·데이터 수명

- 서버는 접수 후 15초, worker는 받은 deadlineAt과 자체 15초 중 빠른 시각을 적용한다. 앱도 최초 전송부터 15초를 지키며 서버 수신·프로세스 시작으로 늘리지 않는다. 첫 음성 20초 대체 정책과 구분한다.
- 계정별 질문 20회/일, 생성 요청 3회/분, 실제 외부 생성 동시 1개다. KST 접수일에 예약하고 receipt 뒤 정상·부분·근거 부족만 차감한다. 실패·미수신·취소는 예약을 해제한다.
- 월 비용 발생 작업 시도 1,000회에 재시도를 포함하며 생성/임베딩 호출·토큰은 별도 저장한다. 외부 호출 0회가 확인되면 월 예약을 돌려주고 미확인 비용을 0으로 추정하지 않는다. 공급자 무료 할당량과 앱 사용자 한도는 별개다.
- 요청 ID·상태·fingerprint·차감·시도 metadata는 접수 후 24시간 보관한다. 원문·좌표·토큰·질의 임베딩은 이 테이블에 넣지 않는다. 입력 비교는 서버 비밀키 기반 HMAC이다. 24시간 뒤 예전 ID의 중복 보장은 없으므로 앱이 오래된 작업을 자동 재전송하지 않는다.
- 질문/답변·문맥은 메모리만 사용하고 30분 미사용·세션 close·프로세스 종료 시 폐기한다. 계정/이야기 전환 때 앱도 기존 세션을 종료한다. 탭/백그라운드만으로 종료하지 않고 복귀 자동 음성을 금지한다.
- 취소·시간 초과 뒤에도 실제 외부 작업이 끝나기 전 동시 생성 잠금을 먼저 풀지 않는다. 늦은 결과는 버리고 시도 비용은 별도로 남긴다. 단일 VM·단일 API 프로세스·SQLite와 DB 파일 잠금을 전제로 하며 다중 서버는 별도 설계다.

## 7. 설치형 worker와 검증 경계

Spring은 패키지를 설치한 Python으로 고정 `ai/worker_entry.py`를 실행한다. 별도 Python HTTP 서버·임의 factory·개인 계정 프로필을 요구하지 않는다. 구형 factory 어댑터는 RAG_RUNTIME_DIR·RAG_ENGINE_FACTORY를 모두 명시하는 별도 호환 경로이며 설치형 worker와 혼용하지 않는다.

| 설정 | 내용 |
|---|---|
| AI_RAG_MODE / AI_RAG_PYTHON / AI_RAG_WORKER | process / 설치 가상환경 Python / 고정 worker의 기존 절대 경로 |
| AI_CONTENT_MANIFEST / RAG_MANIFEST_PATH | Python·Spring이 같은 evidence manifest 사용 |
| RAG_INDEX_PATH / RAG_CORPUS_PATH / RAG_CATALOG_PATH | 같은 버전의 읽기 전용 색인·corpus·catalog |
| RAG_SITE_ID / RAG_STORY_ID / RAG_CONTENT_VERSION | 실제 DB·manifest와 같은 장소·이야기·버전 |
| AI_RAG_SUPPORTS_CONTEXT | 현재 false |
| GEMINI_API_KEY 또는 GEMINI_API_KEY_FILE | 서버 비밀설정으로 하나만 공급. 파일은 저장소 밖·서비스 사용자 소유·0600·비심볼릭 링크 |

.env 예시는 자동으로 읽히는 설정이 아니다. 실제 경로·키는 Git·앱·문서에 넣지 않는다. 요청 HMAC 키는 OpenAI·Gemini 키와 별개다. 키와 질문 payload는 curl 인자나 디스크에 남기지 않으며 질의 캐시는 요청 메모리만 쓴다.

Worker protocol v1은 stdin JSON 하나(64KiB 이하)의 protocolVersion/requestId/siteId/storyId/question/recentTurns/deadlineAt을 받는다. stdout JSON 하나(128KiB 이하)는 protocolVersion/result/error/usage다. result의 status/contentVersion/retrievedChunkIds/sentences와 `{chunkId,anchorId}`를 Spring이 검증한다. 실패 코드는 AI_TIMEOUT / AI_PROVIDER_FAILED / AI_SOURCE_VALIDATION_FAILED / AI_CONTEXT_UNAVAILABLE, usage는 generationCalls/embeddingCalls/totalTokens이며 미확인은 null이다. UID·Firebase 토큰·위치는 Python에 보내지 않는다.

[QA 기록](../qa/ai-api-validation.md)은 원본 품질, 설치·이식성, 서버 계약, 합성 HTTP, 실제 worker 호출을 따로 보고한다. 원본 품질 통과를 이식본 전체 품질·실제 앱·역사 전문가/출시 승인으로 옮겨 쓰지 않는다. 실제 앱·음성 인수는 별도 실행 증거가 필요하다.

지연 대응 A는 앱 대기 표시·15초 종료 안내다. 서비스 전 D(유료 등급 비교 측정)는 사용자 결제·계정 결정 뒤 실행한다. 이후에도 긴 지연이 남을 때만 B(질문 정리 단계 중복 요청 최대 1회)를 별도 변경으로 검토하며 **현재 비활성**이다. 지금의 2회 생성·1회 임베딩·15초·자동 재시도 없음은 그대로다. C(한 호출 통합)·E(FAQ 캐시)는 이번 범위에 넣지 않는다. 유료 개선 효과나 무료 등급이 지연의 원인이라는 인과는 아직 검증하지 않았다.

## 8. 신고·요약·도감의 후속 계약

아래는 **미구현 제안**이며 위 5개 HTTP 경로와 구분한다. 명시 선택·수집 자격·신고 제외·검수 출처 요구는 유지한다.

| 기능 | 제안 연결 | 남은 구현 |
|---|---|---|
| 요약 생성 | POST /summary-previews | 유효 answerIds·명시 선택·수집 자격/기존 수집·최대 3문장·previewId |
| 신고 | POST /reports | answerId·분류·스냅샷·멱등 접수, 성공 뒤 문맥/요약 제외 |
| 저장 직전 검증 | 도감 내부 preview 검증 | UID·story/session·만료·신고 제외 버전을 같은 트랜잭션에서 확인 |

excludeReportedAnswer 내부 함수는 있으나 신고 접수 HTTP·요약 생성/미리보기·도감 저장 전체는 미구현이다. 신고 성공 시 미저장 preview 무효화·저장된 요약 자동 변경 금지 목표를 유지한다. 지훈·연주와 공통 계약·경쟁 조건을 확정하고 원문 영구 저장으로 우회하지 않는다.

## 9. 남은 통합 조건

| ID | 구현·확인된 부분 | 남은 조건·차단 범위 |
|---|---|---|
| L01 | PR #12의 ai-develop 서버·worker | 공통 인증·주소/TLS·실기기 네트워크·회원 DB 연결 |
| L02 | 새 질문 위치 일시 전송·서버 판정·원문 미저장 | 기본 해설과 같은 실제 허용 지점/반경 확정·현장 검증 |
| L03 | 5개 경로·receipt·멱등성·24시간 metadata·30분 메모리·취소/15초 처리 | 앱 소비·재전송/늦은 답변·음성 확인. 최근 문맥은 미지원 |
| L04 | 정릉 37문서·768차원·Top 4·manifest·V3 요청 테이블 | 실제 story·콘텐츠 권리·운영 승인·migration 조율 |
| L05 | 신고 제외 내부 함수 | 신고/요약/저장 HTTP·공통 트랜잭션·만료·버전 미구현 |
| L06 | 공급자 접근·원본 품질/worker 단일 호출 | 제공자 데이터 처리·보관 조건·유료 측정·비용 판단·실앱 공동 인수 |

앱 UI와 기본 해설은 병행한다. 원섭의 로컬 UI·테스트 보고는 브랜치 수신·독립 실행 전까지 사용자 보고로 구분하며 Android 빌드·실기기·음성 완료로 쓰지 않는다. 수요일 전체/최소 목표는 [전달 문서](../handoffs/ai-api-wonseop.md)에서 관리하고 출시 필수 범위를 낮추지 않는다.

전체 인수는 [제품 검증 기준](../qa/validation.md)의 Q02~Q06·AI-AC01~12와 최신 경계 시나리오를 따른다. 내부 전달 후보·합성 시험·단일 실제 호출은 출시 인수 기준을 대체하지 않는다.

## 10. 근거·변경

- 2026-11-02: 민섭 글자/출처/상태 API·원섭 음성 생성/재생 역할을 반영한 v0.3 계약 제안.
- 2026-11-03: PR #12·ai-develop ac01413의 실제 API v0.1.0·설치형 worker와 대조한 v0.4. presenceProof 제안을 현재 presence 입력으로 대체하고 구현·실험 snapshot·미구현 후속 요구·검증 단계를 구분했다. 기본 해설은 최신 사용자 결정에 따라 원섭이 대본·사실/출처 검수·음성을 담당하고 민섭의 RAG 검증과 분리했다.
- [Firebase ID 토큰 서버 검증](https://firebase.google.com/docs/auth/admin/verify-id-tokens), [Gemini 임베딩](https://ai.google.dev/gemini-api/docs/embeddings), [구조화 출력](https://ai.google.dev/gemini-api/docs/structured-output)는 기술 참고 자료다. 현재 구현은 고정 코드 링크, 실제 실행 범위는 QA 기록으로 확인한다.

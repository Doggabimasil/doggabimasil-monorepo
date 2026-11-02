# 도깨비마실 AI·RAG 상세 명세

[기능 PRD](../prd/04-ai-rag.md) · [자료 인수](../handoffs/ai-data-intake.md) · [원섭 API 연동](../handoffs/ai-api-wonseop.md) · [민섭 개발 계획](../planning/ai-development-plan.md)

버전: v0.3 · 2026-11-02 · 상태: 구현 준비용 계약 제안. **서버 주소·인증·현장 판정 계약 미확정, API 미구현·실행 미검증.** 원섭은 예시로 UI를 준비할 수 있지만 외부 연동 가능 상태로 취급하지 않는다. 제품 정책의 원본은 PRD이며 이 문서의 경로·필드·수명 제안은 연결 담당 검토 후 기준선으로 고정한다.

## 1. 구현 책임과 범위

| 책임 | 제공 결과 | 제외·연결 |
|---|---|---|
| 예림 | 역사 자료·출처 인수 묶음과 AI 검증용 답변 초안 | 채택 여부·평가 정답은 민섭 검수 후 고정 |
| 민섭 | 자료 검수·검색 데이터·RAG 처리, 질문/출처/상태 API, 계약·예시·평가 결과 전달 | 첫 연결에 답변 음성 파일·STT·앱 플레이어 포함하지 않음 |
| 원섭 | 질문 API 연동, 글자·출처 표시, 정상/부분 답변의 음성 생성·재생 | 서버 측 음성 기능도 원섭 책임으로 공통 인증·키·비용 체계와 합의. 앱에 공급자 비밀키 배포 금지 |
| 연주 | 공통 토큰 검증·UID·회원 상태·DB 마이그레이션 조율 | AI API는 별도 회원·인증 저장소를 만들지 않음 |
| 지훈 | 공통 앱 상태·저장·도감과 요약 미리보기 소비 | 지훈의 도감 SPEC v0.2는 초안. preview/신고 계약은 8절에서 연결 |

첫 구현 대상은 정릉의 **글자 질문 → 실제 검수 자료 기반 답변/출처 또는 근거 부족**이다. 안전·차감·취소·신고·요약은 단계적으로 연결하되 외부 테스트 제출 준비는 PRD의 필수 범위를 모두 통과해야 한다.

## 2. 현재 저장소와 연결 차이

2026-11-02 원격 확인 기준:

- `main`: 문서·가이드와 도감 SPEC v0.2가 있음. 서버 실행 코드는 아직 이 기준점에 없음.
- `back-develop`의 PR #2 결과: `backend/`, Java 17·Spring Boot·Spring JDBC·Flyway·SQLite, `/api/health/db` 로컬 프로필 확인 API가 있음. Firebase 토큰 검증·AI API 구현은 확인되지 않음.
- `ai-develop`: 서버 초기 설정이 아직 반영되지 않음. **자동 머지하지 않는다.** 실제 AI 구현 브랜치 생성 전 팀의 통합 경로·서버 기준 커밋을 합의한다.
- 실제 `sites.site_id`는 `JEONGNEUNG / UIREUNG / SIMWOOJANG`. 도감 SPEC 예시의 소문자 ID와 차이가 있으므로 AI 초안은 DB의 대문자를 사용하고 공통 계약 검토에서 통일한다.
- stories 시드는 없으므로 아래 `jeongneung-01`은 도감 SPEC과 맞춘 **제안 ID**이며 실제 등록 여부는 미확인이다. 표시 이름으로 ID를 대체하지 않는다.

| 기존 저장 구조 | AI에서 사용할 방법·필요한 합의 |
|---|---|
| rag_chunks: chunk_id·site_id·content·source_title·source_url·collected_at·embedding·embed_model·embed_version·reviewed_at | 검수 완료·현재 장소·동일 임베딩 버전만 검색. reviewed_at이 없으면 제외 |
| embedding BLOB: 주석상 float32 little-endian 768차원 | 실제 호출 모델·차원·정규화와 맞는지 검증. 모델명·차원을 추정해 고정하지 않음 |
| sourceId·발행 기관·자료 버전·사용 조건의 별도 구조 없음 | 자료 manifest와 DB의 안정적 연결 필요. 신규 source 테이블/필드 여부는 연주와 새 마이그레이션으로 합의 |
| reports: wrong_fact / no_source / inappropriate / etc | UI 신고 4종과 같은 의미로 매핑. question은 기본 미저장, 필요한 답변 스냅샷만 보관 |
| 차감·요청 수명·미리보기용 테이블 미존재 | 원문 없는 요청 상태/집계 및 일시 메모리 객체 설계 필요. 도감 save_requests 제안과 역할 구분 |

이미 적용된 V1·V2 SQL은 수정하지 않는다. 지훈 SPEC의 테이블 정의를 그대로 다시 생성하지 않고 연주의 실제 스키마를 기준으로 변경안을 작성한다.

## 3. 자료에서 해설·RAG로 이어지는 처리

1. **인수:** 원본·출처·핵심 사실·평가 초안을 [인수 양식](../handoffs/ai-data-intake.md)으로 받는다. 미확인 필드는 임의 보완하지 않는다.
2. **검수:** 민섭이 원문과 사실·인용·재구성·사용 조건을 확인해 accepted / pending / rejected로 분류한다.
3. **기준본:** 장소·자료·검수 버전을 고정한다. accepted만 대본·RAG·평가의 공통 기준으로 사용한다.
4. **분리 제작:** 대본은 듣기 좋은 문장과 주장별 출처로 구성, RAG는 근거 위치를 잃지 않도록 원문을 나눈다. 완성 대본만 유일한 검색 근거로 쓰지 않는다.
5. **색인:** 약 300~500자·50자 중첩·top-k 4는 실험 시작 제안이다. 문장 경계·고유명사·사건 연결을 확인하고 실제 자료로 조정한다.
6. **검증:** 검색 Recall@4와 답변 근거 적합을 분리 측정한다. 출력의 출처는 현재 검색된 검수 sourceId로 역검증하고 주장과 근거도 대조한다.
7. **공개:** 자료·모델·설정 버전과 평가 결과를 묶어 활성 버전으로 지정한다. 새 색인 작성/검증 중에는 기존 정상 버전을 유지하고 실패한 색인으로 교체하지 않는다.

동일 원본·버전 재처리는 중복 chunk를 만들지 않아야 한다. 원본 변경 시 content hash·버전별로 재분할/재임베딩하고 폐기 자료가 활성 검색에 섞이지 않게 한다. 원본 전체·청크·평가 정답은 개인정보 없는 검수 콘텐츠이며 사용자 대화 원문과 분리한다.

## 4. 질문 처리·문맥·출력 검증

- 인증·회원 상태 → 입력 → 장소/이야기 관계 → 현장 판정 → 중복/한도 → 문맥 해석 → 장소 내 검색 → 생성 → 출처/형식/근거 검증 → 결과 제공 순서로 연결한다.
- 앞뒤 공백을 제거한 Unicode 코드 포인트 기준 1~500자, 내부 공백·줄바꿈은 의미를 임의 변경하지 않는 것을 **제안**한다. 앱·서버 동일 fixture로 확정한다.
- 최근 문맥은 초기 실험안으로 최근 3쌍·사용자 질문 합계 1,500자 내에서 시작한다. 숫자는 PRD 확정값이 아니며 실제 질문·비용 실험 후 결정한다. 명확화 안내도 지칭 이해에는 참고할 수 있지만 역사적 근거로 쓰지 않는다.
- 이전 답변·신고 상태는 서버가 발행한 answerId로 대조한다. 클라이언트가 넘긴 텍스트를 역사 근거로 신뢰하지 않는다. 원문은 요청/세션 일시 메모리만 사용하고 종료·만료·계정/문맥 변경 시 폐기한다.
- 생성 결과는 ANSWERED / PARTIAL / INSUFFICIENT_EVIDENCE / REFUSED / NEEDS_CLARIFICATION으로 분류한다. 검증 실패는 결과 분류로 감추지 않고 요청 FAILED로 처리한다.
- ANSWERED/PARTIAL은 최대 3문장과 유효 출처 필수. PARTIAL의 확인 불가 부분은 별도 구분하고 요약에는 근거 사실만 사용한다. JSON 형식 성공은 사실 정확성 통과와 다르다.
- 근거 부족·거절·명확화는 글자만 제공한다. 정상/부분에만 voiceEligible=true를 제공하되 실제 재생은 원섭이 현장·전면 화면·현재 문맥·단일 재생 조건을 다시 확인한다.

## 5. 질문 API 계약 제안

### 공통 규칙

접두사 `/api/v1/ai`·필드·오류 코드는 제안이다. 모든 개인 요청은 `Authorization: Bearer <Firebase ID token>`, JSON, UTC ISO-8601 시각, UUID 요청 식별자를 사용한다. 서버 토큰에서 UID를 확인하며 요청 본문의 UID는 받지 않는다. 토큰 검증·이메일/삭제 대기 확인을 별도 공통 모듈로 연결한다. 주소·TLS·테스트 계정은 아직 없으며 [전달 문서](../handoffs/ai-api-wonseop.md)에 실제 결과로 채운다.

`contextId`는 장소/이야기 변경 세대, `chatSessionId`는 대화 세션, `clientRequestId`는 앱의 작업 식별자, `requestId`는 서버 작업, `answerId`는 완료 결과를 구분한다. 동일 UID·clientRequestId·동일 본문은 작업/비용/차감 중복 없이 같은 작업을 반환한다. 같은 키·다른 본문은 409다.

### 경로와 목적

| 메서드·경로 | 요청·출력 | 책임 |
|---|---|---|
| POST /questions | 아래 질문 본문 → 202 requestId·state·deadlineAt | 민섭 |
| GET /questions/{requestId} | PROCESSING 또는 결과/실패/종료 상태 | 민섭, 앱 폴링은 원섭 |
| POST /questions/{requestId}/receipts | 앱 수신·표시 가능 시 deliveryId 전달 → 완료·차감 확정 | 민섭·원섭 |
| POST /questions/{requestId}/cancel | 완료 전 취소 → CANCELLED 또는 이미 완료 상태 | 민섭·원섭 |

POST 이후 짧은 폴링으로 결과를 받는 비스트리밍 방식의 **연결 제안**이다. 폴링 간격은 최초 500ms로 실험하고 서버 부하와 앱 타이머를 확인해 합의한다. 이 4개 API가 전부 실제 제공된다는 의미는 아니다.

### 질문 요청 예시

```json
{
  "clientRequestId": "11111111-1111-4111-8111-111111111111",
  "contextId": "22222222-2222-4222-8222-222222222222",
  "chatSessionId": "33333333-3333-4333-8333-333333333333",
  "siteId": "JEONGNEUNG",
  "storyId": "jeongneung-01",
  "question": "검수된 정릉 이야기에서 질문합니다.",
  "presenceProof": "<현장 검증 계약 미확정: 발급·검증 합의 전 공개 차단>",
  "recentTurns": []
}
```

`presenceProof`는 불투명한 검증 참조를 위한 제안 필드이지 현재 발급되는 토큰이 아니다. 단순 onSite=true·임의 문자열을 통과 근거로 사용하지 않는다. 원시 좌표 미저장 정책과 서버 측 검증을 함께 만족할 방법이 L02 해결 전까지 미정이다. 좌표 전송이 필요해지는 선택은 PRD·개인정보 검토부터 한다. 로컬 모의 판정으로 실험한 것은 외부 제공 가능 상태와 구분한다.

recentTurns의 항목·최대 범위·위변조/제외 검증은 L03에서 확정한다. 임의 과거 답변을 넣어 생성 근거를 조작할 수 없어야 하며 신고 성공 answerId는 문맥에서 제외한다.

### 결과 본문 예시

[JSON fixture](../handoffs/fixtures/ai-question-results.json)는 화면 준비용 **합성 예시**이며 역사적 사실·실제 서버 실행 결과가 아니다.

```json
{
  "requestId": "44444444-4444-4444-8444-444444444444",
  "contextId": "22222222-2222-4222-8222-222222222222",
  "chatSessionId": "33333333-3333-4333-8333-333333333333",
  "siteId": "JEONGNEUNG",
  "storyId": "jeongneung-01",
  "state": "DELIVERY_PENDING",
  "result": {
    "answerId": "55555555-5555-4555-8555-555555555555",
    "status": "ANSWERED",
    "text": "연동 확인을 위한 합성 답변입니다.",
    "sources": [{"sourceId":"fixture-source-1","chunkIds":["fixture-chunk-1"],"title":"합성 테스트 자료","publisher":"테스트","url":"https://example.org/fixture","evidence":"합성 답변에 대응하는 테스트 근거"}],
    "voiceEligible": true,
    "summaryEligible": true,
    "contentVersion": "fixture-only"
  },
  "deliveryId": "66666666-6666-4666-8666-666666666666",
  "questionCharge": "PENDING",
  "error": null
}
```

아래는 제안 필드의 의미다. requestId·contextId·chatSessionId·siteId·storyId·state·result·deliveryId·questionCharge·error는 항상 반환하며 미해당 result/deliveryId/error는 null이다. sources의 sourceId는 원문 자료, chunkIds는 검색 조각이다. 모델이 임의 URL을 만들게 하지 않고 검수 manifest에서 출처 표시 정보를 채운다. 이 API는 audioUrl·음성 바이너리·공급자 키를 반환하지 않는다.

| result.status | sources | 음성/요약 | 수신 완료 뒤 질문 차감 |
|---|---|---|---|
<<<<<<< HEAD
| 질문 | 인증 상태(비로그인 허용, 로그인 시 검증된 UID), 장소·이야기·세션·요청 식별자, 현장 판정, 현재 세션 문맥, 확정 질문 텍스트 | 정상·부분 답변·검증된 출처 / 근거 부족 / 안전 거절 / 질문 명확화 / 처리 실패 / 한도 초과 / 취소 | 민섭. 서버는 검증된 UID를 사용하며 같은 요청 재전송을 새 요청으로 계산하지 않음 |
| 근거 검색 | 현재 장소, 검수 완료 자료와 출처 식별자 | 같은 장소의 근거 묶음과 출처 검증 결과 | 예림 자료 수집, 민섭 사실·출처 검수, 연주 저장 구조 검토 |
| 음성 출력 | 텍스트 답변·인물 설정·문맥 식별자 | 원섭에게 전달할 음성 생성 대상과 취소·유효 상태 | 민섭·원섭. 음성 준비가 텍스트 표시를 막지 않음 |
| 요약 미리보기 | 명시적 요약 선택, 현재 세션의 유효 답변·출처, 대상 이야기, 요청 식별자 | 최대 3문장 요약·출처 또는 생성 실패 | 민섭 생성, 지훈 표시·최종 저장. 대화 전체·다른 장소·실패 응답을 섞지 않음 |
| 신고 | 현재 답변 스냅샷·출처·사유·검증된 사용자(로그인 시. 비로그인 신고는 사용자 없음) | 접수 성공·실패, 신고 식별자·검토 기록 | 민섭 접수·검토, 연주 보관·삭제, 지훈 통합 확인 |
| 사용량 | 사용량 주체(회원은 검증된 UID, 비로그인은 D01에서 정할 집계 단위)·요청 식별자·생성 종류·실제 처리 결과 | 허용 여부·차감·다음 이용 가능 시점 | 민섭 주도, 연주 저장 구조, 원섭 음성 실패와 질문 성공의 상태 분리 |
=======
| ANSWERED / PARTIAL | 1개 이상 검증 근거 | 둘 다 가능, PARTIAL의 근거 사실만 요약 | 1회 |
| INSUFFICIENT_EVIDENCE | [] | 둘 다 불가 | 1회 |
| REFUSED / NEEDS_CLARIFICATION | [] | 둘 다 불가 | 0회 |
>>>>>>> f91bc1510495333605868d2a80f41c2a158b40d1

PROCESSING·FAILED·CANCELLED·TIMED_OUT·RESULT_UNAVAILABLE이면 result=null이다. deadlineAt은 최초 생성 응답의 서버 마감 안내 필드로 별도 반환하며 앱의 최초 전송 15초 기한을 연장하지 않는다. deliveryId가 있는 결과의 voiceEligible/summaryEligible은 후보 속성이고 현재 문맥·기한·수신 완료를 확인한 뒤에만 후속 재생·요약에 사용한다. 성공/보류 결과 생성만으로 수신 완료를 가정하지 않고 DELIVERY_PENDING → 앱 receipt → COMPLETED로 전환한다.

### 수신·취소 요청 예시

```json
{"deliveryId":"66666666-6666-4666-8666-666666666666"}
```

receipt는 본인 requestId와 실제 전달된 deliveryId를 검증한 뒤 COMPLETED·questionCharge=CHARGED 또는 NOT_CHARGED로 응답한다. ANSWERED/PARTIAL/INSUFFICIENT_EVIDENCE는 CHARGED, REFUSED/NEEDS_CLARIFICATION은 NOT_CHARGED다. 같은 receipt를 반복해도 동일 완료 결과만 반환한다. 취소 요청 본문은 비우고 본인 작업 상태를 검증해 취소 또는 이미 완료 상태를 반환한다. 구체적인 HTTP 충돌 코드·마감/수신 경합은 L03에서 확정한다.

### 실패·접근 오류 제안

```json
{"code":"AI_SOURCE_VALIDATION_FAILED","message":"출처를 검증하지 못했어요.","retryable":true,"retryAt":null}
```

작업이 생성된 뒤 실패는 state=FAILED·error에 위 구조, HTTP 200 조회 결과로 반환한다. 작업 생성 전 거절은 해당 HTTP와 error 동일 구조를 사용하며 requestId=null일 수 있다. 두 형태를 원섭과 샘플로 확인한다.

| HTTP·상황 | 오류 코드 | 앱 처리 |
|---|---|---|
| 400 입력 | AI_INVALID_QUESTION / AI_CONTEXT_MISMATCH | 입력·장소 수정, 생성 없음 |
| 401 / 403 인증 | AUTH_REQUIRED / AUTH_EMAIL_NOT_VERIFIED / AUTH_ACCOUNT_DELETING | 공통 인증 안내 |
| 403 현장 | AI_NOT_ON_SITE / AI_PRESENCE_UNVERIFIED | 도착·재확인 구분, 생성 없음 |
| 409 중복/진행 | AI_REQUEST_ID_REUSED / AI_REQUEST_IN_PROGRESS | 본문 충돌 수정 / 기존 작업 확인, 자동 새 생성 금지 |
| 429 한도 | AI_RATE_LIMIT / AI_DAILY_LIMIT / AI_MONTHLY_LIMIT | retryAt·한도 안내, 해설·도감 유지 |
| 404 타인/없는 작업 | AI_REQUEST_NOT_FOUND | 존재 여부 누출 없이 접근 거절 |
| 생성 후 실패 | AI_SOURCE_VALIDATION_FAILED / AI_PROVIDER_FAILED / AI_TIMEOUT | 글자 오류·미차감, 수동 1회 재시도 |
| 결과 폐기 | AI_RESULT_UNAVAILABLE | 결과 복구 불가·차감 환원 확인, 사용자 재시도 선택 |

동일 작업 재시도는 새 clientRequestId에 retryOfRequestId를 연결하는 **제안**으로 최초 작업당 최대 1회만 서버에서 검증한다. 단순 재전송은 원래 clientRequestId를 유지한다. 새 질문 전송은 새 작업이지만 기존 분당·일·월 한도와 현장/인증 제한을 모두 다시 적용한다.

## 6. 수명·차감·데이터 설계

- 서버는 UID·작업·상태·수신 확정·사용량·비용 시도만 영구 기록하고 일반 질문/답변 원문·인증 토큰은 기록하지 않는 방향으로 설계한다. 필요한 테이블·기한·탈퇴 삭제는 연주 검토 후 확정한다.
- result·문맥·미리보기는 일시 메모리, 세션 미사용 30분·프로세스 종료·로그아웃/계정·이야기 변경의 폐기 정책을 적용한다. 응답 복구를 이유로 원문을 영구 저장하지 않는다.
- 앱 전송 후 15초를 넘은 결과는 폐기·미차감. 서버 기한·앱 기한·폴링·수신 확인을 같은 작업으로 대조하고, receipt 유실/재전송·서버 재시작 시 차감 확정/환원을 재조정한다.
- deliveryId는 본인 작업·실제 발행한 결과에만 receipt할 수 있게 바인딩한다. receipt는 앱의 수신 가능 확인이며 실제 사람이 읽었다는 증명은 아니다. 수신 마감과 상태 기록 보관 기한·nonce/위변조 방지는 L03에서 확정한다.
- 취소/시간 초과가 먼저 확정되면 늦은 생성·receipt가 COMPLETED나 유효 답변으로 복원하지 않는다. COMPLETED 뒤 취소는 소급 환원하지 않는다.
- 외부 생성의 중단이 불가능하면 실제 시도가 끝나거나 공급자 제한 시간으로 종료될 때까지 동시 생성 잠금을 유지한다. 앱의 화면 타임아웃으로 잠금을 먼저 풀어 두 생성이 동시에 실행되게 하지 않는다. 대기 상태·상한은 원섭과 합의한다.
- 탭/백그라운드는 프로세스·세션 유지 시 처리 계속, 복귀 자동 음성 없음. 종료돼 수신·복구가 불가능하면 미완료 결과·차감 복구 경로 적용. 원문 없는 작업 상태 보관 기한이 없으면 멱등성도 보장되지 않으므로 L03을 해결한다.

## 7. 평가·실행 조건

[AI 평가 양식](../templates/ai/evaluation-template.csv)으로 질문·기대 사실·근거를 먼저 고정한다. 예림의 검증용 답변은 검수 초안이며 평가 정답을 생성된 답에 맞춰 바꾸지 않는다.

- 첫 연결: 정릉 근거 질문 1개 정상 답변·출처 + 자료 밖 1개 보류를 실제 공급자·서버에서 확인.
- 원섭 전달: 동일 명세로 앱 호출·글자/출처 표시, 안내 상태 분기, 음성 대상 구분. 음성 생성·발음·재생 실기는 원섭과 공동 확인.
- 전체 품질: Q02~Q06·AI-AC01~12와 최신 경계 시나리오. 20/5문항 목표를 첫 2건 성공으로 대체하지 않는다.
- 결과에는 모델·콘텐츠·설정·빌드·환경·성공/실패·재시도·검수 근거를 기록한다. 외부 테스트는 인증·현장·신고·삭제·한도 등 미완료가 남으면 차단한다.

main 기준에는 backend가 아직 없으므로 이 문서에서 앱/서버 실행 명령의 성공을 주장하지 않는다. back-develop 기준 구성에서는 JDK 17·gradlew·local 프로필·DB_PATH·/api/health/db부터 확인하고 AI 의존성·자격증명은 별도 합의 후 설정한다. 비밀키를 전달 문서나 Git에 넣지 않는다.

## 8. 신고·요약·도감의 후속 계약

첫 글자 API 뒤 구현하되 PRD의 외부 테스트 필수 범위다. 경로는 아직 제안 목록이며 본 주 API 전달 성공 조건과 구분한다.

| 기능 | 제안 경로·연결 | 확정할 계약 |
|---|---|---|
| 요약 생성 | POST /summary-previews | 명시 선택·수집 자격/기존 수집·유효 answerIds, 최대 3문장·검수 출처·previewId |
| 신고 | POST /reports | answerId·답변 스냅샷·출처·reason·신고 요청 식별자, 접수 성공 뒤 제외 |
| 저장 직전 검증 | 도감 내부 preview 검증 서비스 | UID·storyId·sessionId·답변 ID·만료·신고 제외 버전을같은 트랜잭션에서 검사 |

도감 SPEC v0.2의 summaryPreviewId·previewId 의미를 통일한다. 만료 시간·앱 프로세스 종료·서버 재시작·신고 직후 늦은 생성·저장 경쟁의 확정 순서를 지훈·연주와 합의한다. 신고 접수 성공 시 관련 미저장 preview를 무효화하고 원섭/지훈에게 answerReported(answerId)를 전달한다. 이미 저장한 요약은 자동 변경하지 않는다. 미리보기 원문을 영구 저장하는 방식으로 충돌을 우회하지 않는다.

## 9. 구현 전 결정 목록

| ID | 선행 조건·미정 | 관련자 | 차단 범위 |
|---|---|---|---|
| L01 | 서버 기준 커밋·AI 구현 위치·공통 인증·배포 주소/TLS | 민섭·연주·지훈 | 실제 앱 API 제공 |
| L02 | 기기 내 위치 정책을 지키는 서버 현장 판정·발급/검증·만료 | 민섭·예림·연주 | 외부 질문 API 공개 |
| L03 | 계약 경로·수신 기한·멱등 상태 보관·취소/receipt 경합·문맥 길이 | 민섭·원섭·연주 | 질문 API 기준선·구현 완료 판정 |
| L04 | 자료/이야기/source ID·768차원·선택 모델·마이그레이션 | 민섭·예림·연주 | 실제 색인 등록·검색 |
| L05 | 미리보기/신고/저장 공통 트랜잭션·만료·버전 | 민섭·지훈·연주 | 최종 요약 저장 통합 |
| L06 | 실제 모델·예산·API 접근·제공자 데이터 처리 | 민섭·원섭·연주 | 실제 생성·외부 테스트 |

자료 정리·오프라인 검수·합성 응답 화면 준비는 병행 가능하다. 미정 항목을 통과시킨 척 실제 연동 성공으로 보고하지 않는다.

## 10. 근거·변경

- 2026-11-02: PRD v1.5와 사용자 역할 합의에 따라 민섭은 글자/출처/상태 API, 원섭은 음성 생성·재생으로 분리. 초안 v0.3, 관련자 검토 미완료.
- 실제 코드 확인: GitHub PR #2의 back-develop 서버 초기화·V1/V2 스키마, PR #6의 main 도감 SPEC v0.2. 이 문서에서 다른 담당자의 SQL·SPEC은 수정하지 않음.
- [Firebase ID 토큰 서버 검증](https://firebase.google.com/docs/auth/admin/verify-id-tokens), [Gemini 임베딩](https://ai.google.dev/gemini-api/docs/embeddings), [구조화 출력](https://ai.google.dev/gemini-api/docs/structured-output): 2026-11-02 확인. 구조화된 JSON만으로 근거 정확성은 보장되지 않으며 별도 검증이 필요하다.

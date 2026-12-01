# AI 질문 API 연결

계약 v0.1.0 · 요구사항 CHAT01·CHAT02·CHAT04, D01·D05·D10. 민섭의 질문/글자/출처 API와 원섭의 음성 생성·재생을 분리한다. 이 API는 음성 파일·공급자 키를 반환하지 않는다.

**현재 완료 범위:** Spring Boot 질문 API, RAG 프로세스 연결부, 로컬 합성 인증/위치 테스트. 공통 Firebase 토큰 검증 어댑터와 비회원 질문 주체를 연결했다. 실제 Firebase 익명 인증을 통한 정릉 질문·출처 표시·수신 확인 차감을 내부 앱에서 확인했다. 현장 실측 데이터·배포 주소·지연/실패율과 전체 인수는 별도 검증 대상이다. 정릉 설치형 RAG 코드와 내부 연결용 자료는 ai/에 있으며 [빠른 시작](HANDOFF-QUICKSTART.md)으로 연결한다. 답변 품질 평가·의릉/심우장·출시 판정은 별도다.

[원섭 인수 순서·직접 호출 예제](HANDOFF.md)를 먼저 참고한다.

기계 판독 명세: [OpenAPI JSON](src/main/resources/static/openapi/ai-api.json). 서버 실행 시 `GET /openapi/ai-api.json`에서도 읽을 수 있다.

## 앱 호출 순서

| 메서드 | 경로 | 용도 |
|---|---|---|
| POST | /api/v1/ai/questions | 새 질문 또는 동일 요청의 재전송. 202 |
| GET | /api/v1/ai/questions/{requestId} | 처리 중·결과·실패 조회 |
| POST | /api/v1/ai/questions/{requestId}/receipts | 앱이 기한 내 수신해 표시할 수 있을 때 완료·차감 확정 |
| POST | /api/v1/ai/questions/{requestId}/cancel | 완료 전 취소. 본문 없음 |
| POST | /api/v1/ai/sessions/{chatSessionId}/close | 이야기·계정 전환 전에 세션 원문 폐기. 본문 없음·반복 가능 |

모든 요청은 `Authorization: Bearer <Firebase ID token>`을 사용한다. UID는 요청에 넣지 않는다. 공통 Firebase verifier로 서명·만료·폐기/정지를 검증한 UID를 사용한다. 익명·미인증 이메일도 질문 가능하며, 회원의 삭제 대기 상태는 차단한다. 질문 이용 주체는 `ai_principals`, 선택적 회원 관계는 `users`로 분리한다. 질문만 하려고 가짜 회원을 만들지 않는다. 저장·도감·요약·회원 API의 권한은 완화하지 않는다. 동일 UID가 회원으로 가입하면 질문 한도를 유지한다.

1. 새 질문은 현재 장소·이야기·세션·contextId를 고정해 보낸다. 수동 재시도와 응답 유실 재전송을 구분한다.
2. GET을 짧게 폴링한다. 500ms는 초기 실험값이며 앱은 최초 전송부터 15초를 넘겨 기다리지 않는다.
3. 현재 문맥과 일치하는 DELIVERY_PENDING 결과를 글자·출처로 표시할 수 있게 된 뒤 deliveryId로 receipt를 보낸다.
4. 수신 확인이 유실되면 같은 receipt를 다시 보낸다. 음성 성공·실패와 질문 차감은 분리한다.
5. 취소·시간 초과·이전 문맥의 늦은 답변은 표시/재생하지 않는다. 앱의 15초는 서버 deadlineAt 때문에 연장되지 않는다.
6. 이야기·계정 전환 전 세션 close를 호출하고 앱의 원문도 폐기한다. 앱 강제 종료처럼 알림이 도착하지 않으면 서버는 30분 미사용 만료를 적용한다. 탭/백그라운드만으로 세션 close를 호출하지 않는다.

## 질문 예시

아래 이야기는 **ai-demo 전용 합성 값**이다. 실제 이야기 ID가 아니다. 질문에는 위치를 넣지 않는다.

```json
{
  "clientRequestId":"11111111-1111-4111-8111-111111111111",
  "contextId":"22222222-2222-4222-8222-222222222222",
  "chatSessionId":"33333333-3333-4333-8333-333333333333",
  "siteId":"JEONGNEUNG",
  "storyId":"demo-jeongneung-story",
  "question":"연동 확인 질문",
  "recentTurns":[]
}
```

- 질문은 Unicode 공백을 한 칸으로 정리하고 앞뒤를 제거한 뒤 1~500 코드 포인트다. 이모지 하나도 한 코드 포인트로 센다. HTTP 본문 상한은 16KiB다.
- clientRequestId는 UUID이며 재전송할 때 유지한다. 같은 UID·같은 ID·같은 의미 입력은 같은 작업이다. 질문·문맥·retryOfRequestId가 달라지면 409다. 현장 위치는 fingerprint에 포함하지 않는다. 새 작업만 위치를 검사하며, 동일 작업 재전송에 새 위치는 필요하지 않다.
- recentTurns는 최대 3개의 `{"answerId":"..."}`만 받는다. 서버가 본인·같은 이야기/세션/문맥의 수신 완료 답변을 조회한다. 클라이언트의 질문/답변 원문은 받지 않는다. 최근 사용자 질문 합계 1,500자까지가 초기 기술 설정이다.
- 현재 참고 Python RAG 엔진은 최근 대화 인자를 지원하기 전까지 단일 질문만 연결한다. process 모드의 context-supported 기본값은 false다. 지원하지 않는 문맥은 생성 전에 AI_CONTEXT_UNAVAILABLE로 차단하며 조용히 무시하지 않는다.
- 질문 요청에는 위치(좌표)를 넣지 않는다. 현장 여부는 앱이 기기 안에서 판정하고, `presence`·`locationConsent` 등 알 수 없는 필드는 400 `AI_INVALID_QUESTION`이다. 서버가 개인위치정보를 받으면 위치기반서비스사업 신고 대상이 되기 때문이다.
- 실제 관람 허용 지점은 별도 승인 설정으로 주입한다. sites의 임시 중심 좌표를 실제 허용 지점으로 사용하지 않는다. 예림·원섭의 현장 데이터가 준비되기 전 실제 현장 판정 완료로 표시하지 않는다.

## 응답·차감·음성

항상 requestId·contextId·chatSessionId·siteId·storyId·state·result·deliveryId·questionCharge·deadlineAt·error를 반환한다. 작업 생성 전 거절은 HTTP 오류와 `{"requestId":null,"error":{...}}`를 반환한다.

- state: PROCESSING → DELIVERY_PENDING → receipt 후 COMPLETED. 실패/종료는 FAILED·CANCELLED·TIMED_OUT·RESULT_UNAVAILABLE.
- result: answerId·status·text·sources·voiceEligible·summaryEligible·contentVersion.
- sources: sourceId·chunkIds·title·publisher·url·evidence. 현재 검색된 최대4개 chunk의 anchor만 수용한다. 제목·기관·URL·근거 구절은 서버의 검수 manifest에서 채운다. 형식/ID 검증은 문장 의미·역사 정확성 평가를 대신하지 않는다.
- questionCharge: PENDING·CHARGED·NOT_CHARGED. 생성만 성공하면 PENDING이며 원문을 앱이 표시할 수 있게 수신한 뒤에만 확정한다.

| result.status | receipt 후 질문 차감 | 음성/요약 후보 |
|---|---|---|
| ANSWERED·PARTIAL | 1회 | true |
| INSUFFICIENT_EVIDENCE | 1회 | false |
| REFUSED·NEEDS_CLARIFICATION | 0회 | false |

PARTIAL의 미지원 부분과 근거 부족은 검수 자료의 범위를 밝히는 고정 안내로 표시한다. 안전 거절·명확화 안내는 서로 구분한다. 요약은 별도 후속 API이며 PARTIAL 전체 text를 그대로 사실 요약에 넣으면 안 된다.

voiceEligible은 음성 후보 표시다. 원섭은 실제 음성 시작·재개 때 현장·전면 화면·현재 이야기·단일 재생 조건을 다시 검사한다. 글자 표시는 음성을 기다리지 않는다. 20초 음성 실패 대체·STT·기본 해설·음성 공급자 키는 원섭 쪽 계약에 연결한다.

처리 실패·취소·시간 초과는 result=null·미차감이다. 서버 전체 공급자 보호 한도(분·일) 초과는 접수 전 `429 AI_PROVIDER_BUSY`(retryAt 포함, 작업 미생성·미차감)이다. 대체 공급자까지 실패한 공급자 혼잡·일시 장애는 `AI_PROVIDER_UNAVAILABLE`, 공급자 429 한도는 `AI_PROVIDER_RATE_LIMITED`이며 앱 이용자의 일/월 한도 초과·근거 부족과 구분한다. 둘 다 자동 재시도하지 않고 사용자 선택 재시도 1회만 제공한다. 동일 작업 재전송·receipt 재전송은 재생성/중복 차감하지 않는다. 수동 재시도는 새 clientRequestId와 최초 실패 작업의 retryOfRequestId로 연결하며 같은 의미 입력으로 1회만 가능하다. 재시도의 재시도는 허용하지 않는다.

## 원문 수명·한도·재시작

- 대화/결과/문맥은 메모리에만 두고 30분 미사용·세션 close·프로세스 종료 시 폐기한다. 신고 접수 성공 뒤 `excludeReportedAnswer(uid,answerId)` 연결부를 호출하면 이후 문맥에서 제외한다. 신고 HTTP·요약·도감 저장은 이 PR 범위 밖이다.
- 사용자 승인으로 요청 ID·상태·차감·시도 metadata는 최초 접수부터24시간 뒤 삭제한다. 원문·좌표·토큰·임베딩은 이 테이블에 넣지 않는다. 입력 비교는 서버 비밀키 기반 HMAC이며 위치·토큰은 제외한다.
- 24시간 이후에는 예전 ID의 중복 보장을 제공하지 않는다. 앱은 기한이 지난 작업을 자동 재전송하지 않는다.
- 수신 확인 전 재시작으로 결과를 잃으면 RESULT_UNAVAILABLE·미차감이다. 수신 확인이 이미 끝난 작업은 COMPLETED·기존 차감을 유지한다. 세션 원문이 없으면 result=null, AI_COMPLETED_RESULT_EXPIRED를 반환하며 다시 생성하지 않는다. 이는 미수신 결과 유실과 구분한다.
- 질문에는 일일 횟수 한도를 두지 않는다. 생성 요청은 계정별 3회/분, 동시 생성은 1개로 제한한다. 전체 월 비용 발생 작업 시도 1,000회(재시도 포함)를 예약한다. 두 한도는 `AI_MEMBER_QUESTIONS_PER_MINUTE`(기본 3)·`AI_MONTHLY_GENERATION_LIMIT`(기본 1000) 환경 변수로 재배포 없이 바꾼다(서버 재시작 필요). 외부 호출 0이 확인되면 월 예약을 돌려주고, 사용량 불명은 0으로 기록하지 않는다. 실제 모델/임베딩 호출·토큰은 별도 시도 기록이다.
- 일 합계는 현재 KST 날짜만, 월 전체 비용 시도 합계는 현재 월만 유지한다. 향후 요약은 동일 월 한도 저장소와 조율해야 한다.
- 앱 취소/타임아웃과 실제 외부 작업 종료를 구분한다. 외부 작업이 끝나기 전 동시 생성 잠금을 먼저 해제하지 않는다.
- 단일 VM·단일 API 프로세스와 SQLite를 전제한다. DB별 파일 잠금으로 다른 JVM의 중복 복구를 차단한다. 다중 서버 확장은 별도 설계가 필요하다.
- V1/V2를 수정하지 않고 V3로 4개 테이블을 추가한다. 연주의 다른 V3가 먼저 들어오면 병합 전에 migration 번호와 내용을 조율한다.

## 로컬 시작·검증

JDK17·기존 Gradle wrapper를 사용한다. 기본 프로필에서는 공통 인증 미연결 상태로 차단하며 가짜 인증을 사용하지 않는다.

```sh
cd backend
./gradlew test bootJar
python3 -m unittest discover -s integrations -p 'test_*.py' -q
python3 scripts/smoke-ai-api.py --output-dir /tmp/doggabi-api-smoke-new
```

마지막 명령은 임의의 loopback 포트·합성 DB·메모리의 임의 토큰/HMAC으로 jar를 실행해 HTTP 검증 후 종료한다. Gemini를 호출하지 않는다. 결과/로그 경로는 출력하지만 토큰은 출력하지 않는다. 출력 폴더는 새 경로여야 한다.

앱 UI 개발용 서버를 계속 실행하려면 로컬 환경에 아래 값을 설정하고 실행한다. 비밀값을 Git이나 호출 예시 파일에 넣지 않는다.

- AI_DEMO_ENABLED=true
- AI_DEMO_TOKEN: 로컬에서 만든24자 이상 테스트 토큰
- AI_REQUEST_HMAC_KEY: 서버용32자 이상 임의 값. 중복 확인 기간에 안정적으로 유지한다.
- AI_DEMO_DB_PATH: 데모 전용 DB 경로(기본 ./data/ai-demo.db)

```sh
./gradlew bootRun --args='--spring.profiles.active=local,ai-demo'
```

ai-demo는 127.0.0.1/::1 바인딩만 허용하고 공개 바인딩은 시작 실패한다. 일반 local 프로필만으로는 가짜 인증이 켜지지 않는다. 데모의 storyId는 demo-jeongneung-story다. 서버는 위치를 받지 않는다.

fixture 모드에서는 fixture:abstain·fixture:refused·fixture:clarify·fixture:partial·fixture:bad-source·fixture:timeout으로 화면 분기를 테스트한다. 다른 질문은 합성 답변이다. 이 fixture 단어를 실제 RAG의 답변 규칙에 넣지 않는다.

원섭은 우선 자기 개발 컴퓨터에서 데모를 실행해 연결할 수 있다. 다른 컴퓨터/실기기의 네트워크 연결·HTTPS·실제 로그인 검증은 팀 배포 환경과 앱 디버그 설정에 맞춰 별도로 확인한다. 지금 유료 서버나 음성 서비스를 결제할 필요는 없다.

## 실제 RAG·공통 인증 연결

실제 운영 연결 조건:

1. 공통 `TokenVerifier`를 `FirebaseAiMemberVerifier`가 기본 연결한다. 실제 서버에는 팀 Firebase 서비스 계정을 설정하고, 비회원 질문을 제공하는 프로젝트에는 Anonymous 로그인 제공자를 활성화한다. invalid token은 거절하고, 인증 서비스 장애는 `AUTH_VERIFIER_UNAVAILABLE`로 구분한다. 클라이언트 UID를 신뢰하거나 질문을 위해 가짜 서비스 회원을 만들지 않는다.
2. 실제 stories ID, 승인된 관람 지점/정확도·신선도 설정, 사용 조건을 통과한 콘텐츠 manifest를 준비한다.
3. AI_RAG_MODE=process, AI_RAG_PYTHON/AI_RAG_WORKER/AI_CONTENT_MANIFEST를 절대 경로로 지정한다. production에서는 manifest의 approvedForProduction=true가 필요하다.
4. 현장 허용 지점·반경은 서버가 아니라 앱의 `presence.json`에 둔다(서버는 위치를 받지 않음).
5. 배포 주소·TLS·영구 DB/콘텐츠 위치·키 보관을 설정하고 실제 앱에서 호출·수신·음성 연계를 검증한다. 배포 업체/결제는 아직 선택하지 않았다.

RAG 프로세스 규격과 설치형 worker 연결 방법은 [RAG-WORKER.md](RAG-WORKER.md), 패키지 설치는 [ai/README.md](../ai/README.md)에 있다. 모델·검색 설정을 변경하지 않고 RAG 개선과 API 개발을 독립 진행한다.

### 실제 Firebase 내부 연결 검증

`ai-integration` 프로필은 미승인 실험 콘텐츠와 합성 위치를 이용해 **실제 Firebase 토큰** 연결을 검증하는 내부 전용 모드다. `--doggabi.ai.integration.enabled=true`와 `--server.address=127.0.0.1`(또는 `::1`)이 모두 필요하며 `ai-demo`와 동시 사용하면 시작을 거부한다. 일반 실행의 콘텐츠 승인·현장 설정 요구사항은 유지한다. 실제 Firebase 서비스 계정과 사용자가 발급받은 ID 토큰을 사용하며 개발 토큰·가짜 회원을 생성하지 않는다. DB는 기존 개발 DB를 재사용하지 않고 별도의 테스트 DB로 지정한다. `AI_PRESENCE_CONFIG`에 내부 검증에 사용할 장소별 관측점 JSON의 절대 경로를 반드시 지정한다. 설정 누락 시 시작을 거부하며, 예전 정릉 합성 좌표를 자동 사용하지 않는다. 이 모드의 통과를 콘텐츠 공개 승인·실제 현장 검증·운영 배포 완료로 보고하지 않는다.

## 요약 미리보기·신고

`POST /api/v1/ai/summary-previews`, `GET /api/v1/ai/summary-previews/{previewId}`, `POST /api/v1/ai/reports`와 도감 저장 검증 함수는 [요약·신고 계약](AI_SUMMARY_REPORT_API.md)을 따른다. 요약은 회원 전용·검증 문장 발췌 방식이며 외부 생성 호출을 추가하지 않는다. 신고는 검증된 익명 UID도 이용한다. 최종 도감 저장은 별도 연결한다.


## 공개 장소 목록

`GET /api/v1/sites`는 인증·위치 없이 정릉·의릉·심우장 순서의 공개 메타데이터를 반환한다. MAP01·D09 연동 계약이며 현장 확인·AI·수집 권한을 부여하지 않는다.

```json
{"schemaVersion":1,"contentVersion":"sites-v1-<공개 필드 해시>","items":[{"siteId":"JEONGNEUNG","name":"정릉","lat":37.6026,"lng":127.0104,"categoryCode":"ROYAL_TOMB","persona":"신덕왕후","coordinateStatus":"PROVISIONAL","story":{"storyId":"JEONGNEUNG-01","title":"도성 밖으로 옮겨진 능"}}]}
```

- `items`는 DB에 등록된 지원 장소만 반환한다. 분류는 정릉·의릉 `ROYAL_TOMB`, 심우장 `HISTORIC_SPACE`다.
- `story`는 DB `seq=1`의 `storyId`·`title`만 제공하며 미등록 시 `null`이다. 내부 시험 이야기·본문·음원 경로는 공개하지 않는다. 메타데이터가 있어도 음원·검수 완료를 뜻하지 않는다.
- `coordinateStatus`는 DB에 `PROVISIONAL`/`VERIFIED`로 보관한다. 기존 임시 좌표는 V10에서 `PROVISIONAL`로 유지하며 확인 없이 검증 완료로 승격하지 않는다. 앱 debug만 임시 좌표를 허용하고 release는 검증 좌표가 필요하다. 현장 판정의 승인 관측점 설정과 별개다.
- 목록 `contentVersion`은 공개 필드가 바뀌면 바뀌는 `sites-v1-<16자리 해시>`다. RAG 근거의 `contentVersion`과 다른 계약이다.
- 응답에는 모든 지원 장소가 포함된다. 위 예시는 한 항목의 필드 형식만 보여준다.

### 운영정보·관람료·출처 확장 (로컬 구현)

기존 공개 장소 응답에 `visitingInfo`를 추가했다. 공유 원본·필드·버전 갱신·앱 캐시·구버전 호환·검증·배포 인계는 [공개 장소 API 변경안](PUBLIC_SITE_API.md)을 따른다. 이 절은 운영 배포 완료를 뜻하지 않는다.


## 도보·대중교통·자동차 길찾기

`POST /api/v1/directions`는 앱에서 선택한 `siteId`, `mode`(`walk`, `transit`, `drive`),
출발지의 `lat`(위도), `lng`(경도)를 받는다. 목적지는 서버의 검수 좌표를 우선 사용하며,
미검수 장소에는 공식 방문 안내 지도점을 사용한다. 안내 지도점은 출입구 실측 좌표가 아니다.
응답 `routes`에는 거리(m), 소요 시간(초), 환승 횟수(도보는 -1), 구간별 안내와 좌표가 담긴다.
구간별 `durationSeconds`와 `stopCount`는 소요 시간(초)과 승차 지점 이후 하차까지의 정거장 수다. 누락된 값은 -1이다. `stopNames`에는 해당 승차 구간의 정거장 이름이 순서대로 담긴다.
대중교통 구간의 `vehicleName`과 `vehicleType`에는 제공된 대표 차량의 이름과 종류가 담기며, 정보가 없으면 빈 문자열로 반환한다.
버스 구간의 `vehicles`에는 해당 구간에서 탈 수 있는 버스의 `name`과 `type`이 제공처 순서대로 담긴다.
이름이 있는 버스 후보가 없거나 버스 구간이 아니면 빈 배열을 반환한다.
경로 없음은 빈 배열로 반환한다. 경로 결과는 저장하거나 재사용하지 않는다.

각 경로의 `labels`에는 추천 이유가 담긴다. 대중교통은 `FASTEST`(최소시간), `LEAST_WALK`(최소도보), `OPTIMAL`(제공처 첫 추천)이며,
같은 승차 구성이 여러 기준에서 뽑히면 한 경로에 태그를 합쳐 최대 3개 경로를 반환한다.
도보는 요청에 `"compare": true`를 넣으면 큰길 우선 경로와 최단 경로를 함께 조회해 `FASTEST`, `BROAD`(큰길)를 붙인다.
두 경로가 같거나 최단 경로가 더 빠르지 않으면 한 경로에 두 태그를 함께 붙인다. 이때 제공처 도보 조회를 두 번 사용한다.
`compare`를 생략하면 `labels`는 빈 배열이다.
대중교통 승차 구간의 `intermediateStops`에는 승·하차 사이 통과 정류장의 `name`, `lat`, `lng`가 순서대로 담긴다.
서울시 공공데이터의 버스정류소·지하철역 좌표와 이름·경로가 맞는 정류장만 포함하므로 `stopNames`보다 적거나 빈 배열일 수 있다.
출발지가 도착 좌표와 같으면 422 `DIRECTIONS_SAME_LOCATION`을 반환한다.

`POST /api/v1/directions/walking-connection`은 `siteId`와 `from`, `to` 좌표 객체를 받아
승차 전이나 환승에 필요한 도보 경로를 동일한 응답 형식으로 반환한다.
도보 호출 한도를 공유하며, 해당 구간을 조회할 수 없으면 별도 경로를 표시하지 않는다.

`POST /api/v1/directions/addresses`는 `{"address":"주소, 지역명 또는 장소명"}`을 받아
출발지 선택 후보 `matches`를 반환한다. 장소 검색은 정확히 일치하는 이름과 대학교 약칭을 우선하고, 나머지는 제공처의 정확도순을 유지한다.
현재 위치의 `lat`과 `lng`가 있으면 가까운 장소 후보도 조회해 정확도순 후보와 합치고 중복을 제거한다.
같은 유형의 이름 일치 결과와 주소·출구 검색은 거리순으로 반환한다. 각 후보에는 표시 이름 `address`, 보조 주소 `detail`,
위도 `lat`, 경도 `lng`가 포함된다.
검색어와 결과를 저장하지 않는다.

서버는 무료 제공량 보호를 위해 종류별 호출 한도를 두며 초과하면 429 `DIRECTIONS_LIMIT`을 반환한다.
도보는 분당 60건, 대중교통과 자동차는 분당 30건이고 각각 하루 950건이다(카카오 도보·대중교통 무료 제공량은 하루 1,000건).
출발지 검색은 분당 120건, 하루 20,000건이다(카카오 장소·주소 검색 무료 제공량은 각각 하루 100,000건, 검색 한 번에 최대 3건 호출).

카카오 REST API 키는 백엔드 환경변수 `KAKAO_MAP_REST_API_KEY`로만 주입한다.
카카오 키가 없으면 도보·대중교통 경로와 출발지 검색에 503을 반환한다. 무료 한도 보호를 위한 서버 집계는 프로세스 단위이며
서버를 재시작하면 초기화된다.

자동차는 네이버 클라우드 Maps의 Directions 5로 조회한다.
`NAVER_DIRECTIONS_CLIENT_ID`와 `NAVER_DIRECTIONS_CLIENT_SECRET`은 백엔드 환경변수다.
로컬에서는 `backend`에서 `./scripts/start-local-directions.sh --save-keys`를 한 번 실행해
카카오 REST API 키, 네이버 Client ID, 네이버 Client Secret을 숨김 입력한다.
스크립트는 세 값을 Git에서 제외된 `backend/secrets/directions.env`에 저장하고 다음 실행부터 읽는다.
이미 설정한 환경변수가 있으면 그 값을 우선 사용한다.

`backend`에서 `./scripts/start-local-directions.sh --firebase`를 실행하면 Firebase를 사용하는
일반 로컬 백엔드가 시작된다. Firebase JSON의 기본 위치는 `backend/secrets/doggabimasil-firebase-key.json`이며
파일이 다른 곳에 있으면 `FIREBASE_CREDENTIALS`로 지정한다. Firebase 없는 데모는
`./scripts/start-local-directions.sh`를 실행한다. 카카오 키가 환경과 파일에 모두 없으면
터미널에서 숨김 입력을 받는다. `--naver`를 붙이면 네이버 인증 정보도 없을 때 입력을 받는다.
안드로이드 디버그 빌드에
`-PdoggabiApiBaseUrl=http://127.0.0.1:8080/`를 지정하고 `adb reverse tcp:8080 tcp:8080`로 연결한다.

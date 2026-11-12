# 민섭 → 원섭: 정릉 해설·RAG API 연결 안내

현재 설치·자료·문맥·모델 구성은 [AI 런타임 0.2.0 인계](../handoffs/ai-runtime.md)를 따른다. 아래 11월 3~4일 내부 연결 계획·실행 기록은 당시 기준을 보존한 이력이며 현재 설정으로 복사하지 않는다.

2026-11-04 통합 갱신: 로그인·해설·질문 앱은 [PR #21](https://github.com/Doggabimasil/doggabimasil-monorepo/pull/21)로 `front-develop`에 병합됐다. 비회원 질문·신고 허용과 인증/한도 변경은 [비회원 AI 설계](../spec/07-guest-ai-access.md)를 따른다. 합성 서버 연결·Firebase 초기화 확인과 실제 익명 인증/API·실제 모델 앱 수신 완료는 구분한다.

[제품 PRD](../prd/04-ai-rag.md) · [상세 계약 SPEC](../spec/04-ai-rag.md) · [이번 주 계획](../planning/ai-development-plan.md) · [검증 상태](../qa/ai-api-validation.md)

문서 v0.7 · 2026-11-03 · 상태: 서버 코드·계약은 PR [#12](https://github.com/Doggabimasil/doggabimasil-monorepo/pull/12)로 `ai-develop`에 병합됐다(`ac0141309071c31c980bb51e1501a8fe47a0078d`). 자료·설정 도구를 포함한 새 내부 인수 묶음은 `ai-develop`의 `84d2714`와 JDK 판정 수정 `0237b31` 기준으로 설치·합성 공급자 연결을 검증했다. 실제 앱 인수·Windows/WSL2·운영 배포·`main` 반영은 아직 완료가 아니다.

## 1. 수요일 11월 4일 목표

최종 목표는 **정릉 선택 → 기본 해설 듣기 → 질문 → 답변 글자·출처 → 답변 음성**의 연속 내부 시연이다. 전체 연결이 어려우면 **정릉 기본 해설 1개를 앱에서 실제로 듣는 흐름**을 최소 목표로 먼저 확보한다.

1. 검수한 기본 대본·음원을 앱에 연결해 사용자 동작으로 시작·일시정지·중단 지점 재개와 실제 소리 출력을 확인한다. 제작·검수 책임은 3절을 따른다.
2. 질문 API를 연결해 근거 질문의 정상 답변·출처와 자료 밖 질문의 글자 보류, receipt·중복 차감 방지를 확인한다.
3. 정상·부분 답변의 음성 생성·재생까지 연속 확인한다. 보류는 글자만 표시하며 늦은 결과·음성은 폐기한다.

질문 API나 답변 음성을 기다리느라 기본 해설 제작·재생을 함께 멈추지 않는다. 최소 목표만 달성하면 기본 해설만 완료로 보고한다. 파일 제작·모의 응답·음성 후보 분기만으로 실제 재생이나 전체 흐름을 완료 처리하지 않는다. 내부 시연에서 인증·현장·이야기 매핑을 개발용 설정으로 대체했다면 그 범위를 기록한다. 이 일정상 최소 목표는 PRD의 현장 재생 조건이나 출시 필수 범위를 면제하지 않는다.

## 2. 현재 제공된 것과 아직 필요한 것

| 구분 | 확인된 상태 | 다음 연결 조건 |
|---|---|---|
| 서버·RAG 코드 | 설치형 `ai/` 16파일과 Spring 질문 API가 PR #12로 `ai-develop`에 병합. 새 내부 인수 묶음의 설치·서버 연결 검증 완료 | 코드·자료·실행 도구를 최신 `ai-develop`에서 함께 받음 |
| 실행용 API | 앱용 API v0.1.0, worker protocol v1. 상세 문서 버전과 API 버전은 별개 | [API 안내](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ac0141309071c31c980bb51e1501a8fe47a0078d/backend/API.md)·[OpenAPI](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ac0141309071c31c980bb51e1501a8fe47a0078d/backend/src/main/resources/static/openapi/ai-api.json)·SPEC을 같은 기준으로 사용 |
| 검증 | 원본 RAG 평가, 설치본·합성 환경의 HTTP 4가지, 실제 모델 worker 질문 1건을 구분해 확인 | 결과·제한은 QA 문서에서 관리. 실제 앱·Firebase·현장·음성 검증으로 확대하지 않음 |
| 새 인수 도구 검증 | macOS의 깨끗한 로컬 clone(공백 포함 경로)에서 helper 30/30, 설치·서버 연결 검사 29 assertions 통과 | 고정 버전 worker·가짜 공급자로 확인. 이 검증의 실제 키 접근·실제 모델 호출은 0회이며 품질 재평가가 아님 |
| 콘텐츠 | 민섭·예림이 수집·보강한 정릉 37문서·27출처·106 anchor. `ai/content/jeongneung/`에 index/corpus/catalog/manifest 4파일과 `content-info.json`을 코드와 함께 포함 | 비공개 GitHub 저장소의 같은 묶음 사용. 내부 합성 이야기 `integration-jeongneung-01`과 미승인 상태를 유지. 운영 이야기·권리 승인은 후속 |
| 내부 주소·인증·현장 | 실행 도구가 전용 DB·loopback 주소·개발 토큰·합성 회원/이야기/현장 설정을 준비 | 서버용 Gemini 키는 첫 실행 전 서버 환경에 별도 주입. Android USB 연결은 빠른 시작의 `adb reverse` 절차 확인. 실제 Firebase·현장·배포/TLS와 구분 |
| 기본 해설·음성 | 검수된 완성 대본·음원의 공급 및 실제 앱 재생은 미확인 | 3절의 제작 담당이 준비 상태와 실행 결과 확인 |
| 최근 대화 | 현재 RAG는 단일 질문만 지원 | `recentTurns=[]`, `AI_RAG_SUPPORTS_CONTEXT=false` 유지. 후속 지칭 기능 완료로 보고하지 않음 |
| 앱 UI | 사용자 보고상 원섭의 로컬 `feature/front/narration-wonseop`에 확장/미니 플레이어·캐릭터 질문 시트·NarrationViewModel·테스트가 있음. 지도 연결·위치 유도는 없다고 보고됨 | 원격 브랜치는 아직 없음. 코드 리뷰·빌드·테스트 통과는 미확인 |

새 묶음 [84d2714](https://github.com/Doggabimasil/doggabimasil-monorepo/commit/84d2714)와 [JDK 수정 0237b31](https://github.com/Doggabimasil/doggabimasil-monorepo/commit/0237b31)에서 Python 설치·bootJar·launcher·실제 Spring과 고정 worker를 연결해 정상/보류·출처·POST receipt 중복 차감 방지·재시작 토큰/HMAC 유지·전용 DB·종료 후 포트 해제·생성물 Git 제외를 확인했다. 처음 발견한 JDK의 `64-Bit` 오판은 실제 Java 버전 속성만 판정하도록 수정하고 회귀를 추가했으며 초기 실패 기록도 보존했다. 상세 결과와 검증 경계는 [QA 기록](../qa/ai-api-validation.md)을 따른다.

## 3. 각자 공급할 산출물

| 산출물 | 공급·연결 책임 | 준비 상태와 확인할 내용 |
|---|---|---|
| 기본 해설 대본·음원 | 원섭이 대본 초안·사실/출처 검수·음성 제작·플레이어 연결 담당 | 예림은 원자료·출처·해설 구성안을 제공. 최종 검수 대본·음원·이야기 연결을 별도로 확인 |
| RAG/API 실행 묶음 | 민섭, 자료 수집·보강은 민섭·예림 공동 | 코드·정릉 선별 자료·버전·경로 설정 도구·오류 계약을 같은 비공개 GitHub 브랜치로 제공. 도구가 내부 전용 DB와 개발 설정 생성. 음성 파일은 질문 API 응답에 포함하지 않음 |
| 첫 서버 실행 | 실행 담당이 팀 서버용 Gemini 키를 서버 환경으로 주입 | `GEMINI_API_KEY` 또는 저장소 밖 보안 키 파일을 가리키는 `GEMINI_API_KEY_FILE`이 필요. 키를 이미 제공한 상태로 보지 않으며 Git·채팅·앱에 포함하지 않음 |
| 운영 이야기·인증 후속 | 연주가 실제 DB의 storyId/site 관계·공통 Firebase 검증 인터페이스를 확인하고 민섭이 질문 서버에 연결 | 수요일 내부 연결은 도구의 합성 설정으로 진행. 운영에서는 앱의 Firebase ID token을 검증하며 개발 토큰을 사용하지 않음 |
| 운영 현장 설정 후속 | 예림·원섭의 관람 허용 지점 자료를 확인하고 민섭이 서버 설정에 연결 | 내부 합성 위치를 실제 방문 인증으로 쓰지 않음. 임시 sites 중심 좌표와 별도로 실측 지점·반경·정확도·신선도 확인 |
| 앱·답변 음성 | 원섭 | 글자·출처·상태·receipt 연결 후 정상·부분 답변의 음성 생성·재생. 공급자 키·비용·인증은 공통 서버 체계와 조율 |

먼저 [원섭 빠른 시작](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ai-develop/backend/HANDOFF-QUICKSTART.md), 다음 [서버 인수 안내](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ai-develop/backend/HANDOFF.md), 마지막으로 [API 안내](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ai-develop/backend/API.md)를 읽는다. [실행 도구](https://github.com/Doggabimasil/doggabimasil-monorepo/blob/ai-develop/backend/scripts/start_ai_handoff.py)가 경로·전용 DB·개발 설정을 만들므로 수요일 내부 연결용 자료 파일을 민섭에게 따로 받아 기다리는 단계는 두지 않는다. 비공개 저장소 접근 권한과 초기 서버 키는 필요하다.

`docs`는 공유 문서, `ai-develop`은 실행 코드·선별 콘텐츠의 기준이다. 내부 인수 묶음은 PR #15로 `ai-develop`에 병합됐으며 코드 링크는 이 공유 브랜치를 따른다. 설치형 worker와 이전 factory 어댑터 설정을 혼용하지 않으며 개인 실험 코드·경로·프로필·평가 정답을 복사하지 않는다. 저장소가 비공개라는 사실은 자료의 운영·공개 사용 승인을 뜻하지 않는다.

민섭은 RAG 자료 채택·답변 근거·API 검증을 담당하고 원섭은 기본 해설 대본을 검수한다. 같은 근거의 사실 정정은 양쪽 콘텐츠에 반영한다.

## 4. 앱 호출·대기·재시도 핵심

1. 현재 이야기의 contextId·chatSessionId를 유지하고 새 작업에만 clientRequestId를 만든다. 새 질문은 인증·장소/이야기·현장·한도를 검사하며 UID나 이전 대화 원문을 앱 요청에 넣지 않는다.
2. POST 후 requestId로 조회한다. 응답 유실로 같은 작업을 확인할 때는 기존 clientRequestId를 유지한다. 구현 경로·필드·오류는 SPEC과 공개 OpenAPI를 따른다.
3. PROCESSING에서는 대기·취소를 제공한다. 최초 전송부터 최대 15초이며 6초 이상 기다리면 지연 안내를 보조로 표시한다. 폴링·탭 복귀·음성 준비로 기한을 늘리지 않는다.
4. 현재 문맥·세션에 맞는 DELIVERY_PENDING 결과를 기한 내 글자·출처로 표시할 수 있을 때 deliveryId로 receipt를 보낸다. 같은 receipt 재전송은 중복 차감하지 않으며 음성 성공을 기다리지 않는다.
5. 15초가 지나면 기다리기를 종료하고 늦은 글자·음성을 폐기한다. 이 종료를 cancel API로 자동 변환하지 않고 원 작업 상태를 확인한다. 사용자가 명시적으로 취소한 CANCELLED는 실패 재시도 대상과 다르다.
6. FAILED/TIMED_OUT/RESULT_UNAVAILABLE의 재시도 자격·retryable/retryAt을 확인한 뒤 사용자 선택으로 수동 1회만 재시도한다. 새 clientRequestId와 최초 실패 작업의 retryOfRequestId를 쓰고 같은 질문·site/story·context/session을 유지한다. 현재 위치·한도도 다시 검사한다. 재시도의 재시도는 없으며 질문을 수정하면 새 전송으로 구분한다.
7. 정상·부분 답변에만 voiceEligible이지만 실제 음성 시작·재개 때 현장·전면 화면·현재 이야기·단일 재생을 다시 확인한다. 기본 해설도 사용자 동작과 기존 현장 정책을 지킨다. 탭·백그라운드 복귀 시 음성을 자동 재생하지 않는다.

| 답변/종료 상태 | 글자·출처와 차감 | 음성 |
|---|---|---|
| ANSWERED / PARTIAL | 근거 있는 부분과 확인 불가 부분을 구분. receipt 후 1회 차감 | 조건 충족 시 가능 |
| INSUFFICIENT_EVIDENCE | 근거 부족 안내·질문 수정. receipt 후 1회 차감 | 없음 |
| REFUSED / NEEDS_CLARIFICATION | 안전 거절·대상 구체화 안내. 미차감 | 없음 |
| 실패·취소·시간 초과·이전 문맥 | 실패 안내 또는 결과 폐기. 미완료 결과 미차감 | 없음 |

현재 자동 재시도·중복 모델 요청은 없다. 서비스 전 유료 등급을 측정하고 질문 정리의 긴 지연이 남을 때만 중복 요청 1회를 별도 변경으로 검토한다. 현재의 생성 최대 2회·임베딩 최대 1회·총 15초·모델·보류 정책은 유지한다.

## 5. 앱 작업을 이어가는 순서

- 원섭의 기존 로컬 해설 브랜치를 보존하고 원격에 push → `front-develop` 대상 PR → 리뷰·사용자의 머지 승인 순서로 진행한다. 이미 작성한 화면을 다시 만들거나 브랜치를 초기화하지 않는다.
- 연주의 `feat/front/login-yeon`에 있는 실제 Android 소스와 프로젝트 루트·Gradle 설정·앱 모듈 기준을 맞춘다. 원격 `front-develop`의 `.gitkeep`만 보고 앱 코드가 어디에도 없다고 판단하지 않는다.
- UI PR이 승인·병합된 뒤 갱신한 `front-develop`에서 새 API 연동 작업 브랜치를 만든다. 서버는 앱과 별도 폴더에서 최신 `ai-develop`을 받는다. 파트 브랜치끼리 무조건 연쇄 머지하거나 `main`으로 승격하지 않는다.
- 원섭의 Windows 앱 개발은 기존 Android Studio에서 유지하고 서버만 WSL2 Ubuntu의 별도 Linux 폴더에서 실행한다. 설치·Windows localhost·Android USB 연결은 빠른 시작의 Microsoft/Android 공식 안내 순서로 확인한다. 현재 실행 검증은 macOS 기준이며 Windows/WSL2와 실기기 연결은 미검증이다.
- 빠른 시작의 실행 도구는 실제 Gemini RAG와 loopback 전용 합성 인증·위치·이야기를 조합한다. USB Android는 `adb reverse`와 디버그용 localhost HTTP 설정으로 연결하며 실제 기기 성공을 따로 확인한다. 배포 서버 주소·TLS·운영 Firebase·현장 인증 완료로 확대하지 않는다.

## 6. 함께 확인할 완료 기준

- 최소 목표: 검수한 정릉 대본·음원이 실제 앱의 같은 이야기에 연결돼 시작·일시정지·재개·소리 출력을 확인했다.
- 질문 연결: 같은 API 버전으로 정상 답변·출처와 자료 밖 보류, receipt·중복 차감 방지·오류 표시를 확인했다.
- 최종 목표: 기본 해설부터 질문 글자·출처·정상/부분 답변 음성까지 연속 시연했다. 취소·시간 초과·이야기/계정 전환 후 늦은 결과를 폐기했다.
- 실행한 앱 빌드·기기·네트워크·서버/API·콘텐츠 버전과 실제/합성 범위, 미완료 의존성을 기록했다. 로컬 UI 사용자 보고·서버 단독 성공·모의 응답을 실제 앱 성공과 구분했다.

상세 품질·테스트 결과는 QA에서, API/worker 필드는 SPEC과 코드 계약에서 관리한다. 실제 팀 인수·앱 통합·출시 판정은 해당 실행 기록으로 확인한다.

## 변경 이력

| 버전·일자 | 변경 |
|---|---|
| v0.6 · 2026-11-03 | 새 묶음·JDK 수정 기준의 helper/깨끗한 clone 합성 공급자 검증 반영. 초기 실패 보존·실제 모델 0회·Windows WSL2 경로와 미검증 범위 명시 |
| v0.5 · 2026-11-03 | 코드·정릉 선별 콘텐츠·자동 설정 도구를 함께 받는 내부 인수 경로와 초기 서버 키 조건 반영. 운영 의존성·새 실행 검증·실제 앱 완료는 분리 |

- 2026-11-03: 내부 인수 묶음 PR #15의 ai-develop 병합을 반영하고, 작업 브랜치 정리 후에도 열리도록 코드·자료·실행 안내 링크를 ai-develop으로 고정했다.

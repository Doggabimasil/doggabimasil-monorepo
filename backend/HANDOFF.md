# 원섭 연결 시작 안내

2026-11-03 · 질문 API 계약 v0.1.0 · 구현 PR #12 → ai-develop, 병합 전. [API 계약](API.md) · [OpenAPI](src/main/resources/static/openapi/ai-api.json) · [RAG 연결](RAG-WORKER.md).

## 지금 연결할 범위

민섭은 질문/출처/상태 API·검수 콘텐츠 연결 도구·오류 예시를 제공한다. 원섭은 자기 개발 환경에서 loopback 데모를 실행하고 질문 입력 → 답변/출처 표시 → 음성 후보 분기를 연결한다. 실제 인증·다른 기기의 네트워크·배포는 후속 통합이다. 이 안내는 원섭에게 전달 가능한 문서이며 메시지 전송·실제 인수 완료를 뜻하지 않는다.

기본 해설/음성은 질문 RAG와 별도다. 완성 대본 작성의 담당은 기존 문서 사이에 차이가 있으므로 이 계약에서 임의 확정하지 않는다. 자료·출처/해설 구성안은 제공 가능하나 대본의 사실 검수와 작성 역할은 별도 확인한다.

## 로컬 인수 순서

1. PR 작업 브랜치의 backend를 JDK17로 빌드한다. `./gradlew test bootJar`.
2. `python3 -m unittest discover -s integrations -p 'test_*.py' -q`로 연결 도구를 검사한다.
3. `python3 scripts/smoke-ai-api.py --output-dir <새 개인 결과 폴더>`로 실제 jar/HTTP 인수 검사를 한다. 테스트가 임의 loopback 포트·전용 DB·임의 토큰을 준비하고 서버를 종료한다. Gemini 호출은 없다.
4. 계속 실행할 때는 API.md의 ai-demo 환경 설정을 사용한다. 인증/위치는 합성 값이다. 첫 실행에 실제 Firebase 키나 유료 서버가 필요하지 않다.
5. 앱 또는 아래 CLI로 동일 API 계약을 확인한다. 글자 수신·표시 가능 후 receipt를 보내며 음성 성공을 기다리지 않는다.

## 직접 호출 예제

API.md의 질문 JSON을 자기 컴퓨터의 `request.json`에 저장한다. UUID 3개와 `presence.measuredAt`을 현재 값으로 바꾼다. AI_API_TOKEN에는 데모 서버와 같은 테스트 토큰을 로컬 환경으로 주입한다. 토큰을 명령 인자나 JSON 파일에 쓰지 않는다.

```sh
python3 scripts/ai_api_client.py --base-url http://127.0.0.1:8080 < request.json
```

기본 호출은 DELIVERY_PENDING을 조회할 뿐 수신 확인을 하지 않는다. **실제 앱의 표시 준비를 모의하고 질문 횟수까지 확정**하려면 아래처럼 명시한다.

```sh
python3 scripts/ai_api_client.py --base-url http://127.0.0.1:8080 --acknowledge < request.json
```

같은 요청 확인은 기존 clientRequestId를 유지한다. CLI 통신 실패 후 새 UUID로 무조건 재전송하지 않는다. 이 도구는 답변을 stdout에 표시하므로 개인 테스트 결과로 취급하고 실제 대화를 공용 로그로 업로드하지 않는다. 실제 API 토큰은 HTTPS에서만 보내며 loopback 개발만 HTTP를 허용한다. CLI는 인증 헤더가 다른 호스트로 전달되지 않도록 리다이렉트를 따르지 않는다.

## 앱 분기 확인표

| 경우 | 호출/상태 | 표시·후속 동작 |
|---|---|---|
| 정상 | 합성 일반 질문 → ANSWERED | 글자·출처, receipt 후 CHARGED, 음성 후보 |
| 부분 | fixture:partial → PARTIAL | 근거 있는 부분과 확인 불가 구분, receipt 후 CHARGED |
| 근거 부족 | fixture:abstain → INSUFFICIENT_EVIDENCE | 글자 안내만, receipt 후 CHARGED |
| 안전/명확화 | fixture:refused / fixture:clarify | 글자만, receipt 후 NOT_CHARGED |
| 출처 오류 | fixture:bad-source → FAILED | 정상 답처럼 표시하지 않음, 미차감 |
| 취소/시간 초과 | cancel / fixture:timeout | 늦은 글자·음성 폐기, 미차감 |
| 재전송 | 같은 clientRequestId | 같은 작업, 생성·차감 중복 없음 |
| 이전 문맥 | 다른 contextId·이야기 | 해당 화면에 표시/재생 금지 |
| 세션 종료 | session close | 앱 원문도 폐기, 완료 차감은 유지 |

fixture 단어는 데모에서만 사용하며 실제 RAG 처리 규칙에 넣지 않는다. 음성 시작/재개 때 현장·전면 화면·현재 이야기·단일 재생은 원섭 쪽에서 다시 확인한다.

## 최근 대화 연결 조건

API는 recentTurns에 앞 답변 ID 최대3개만 받고, 본인·같은 세션/이야기/문맥·수신 완료·신고 제외를 검증한다. RAG에는 원질문과 검증된 최근 질문/답변을 **별도 필드**로 전달한다. 앞 대화는 지칭 해석용이며 역사적 근거가 아니다.

클로드 쪽 엔진이 `answer(question, recent_turns=...)`를 지원하기 전에는 AI_RAG_SUPPORTS_CONTEXT=false를 유지한다. 지원 전 요청은 AI_CONTEXT_UNAVAILABLE로 차단한다. 연결부는 지원 엔진에 원질문/문맥을 그대로 전달하는 오프라인 시험을 포함한다. 실제 엔진에서 후속 질문·모호한 지칭·신고 답변 제외를 검증한 뒤 true로 전환한다. 미지원 상태를 문맥 기능 완료로 보고하지 않는다.

## 후속 통합에 넘길 항목

- 연주: 실제 Firebase 검증 bean·stories 실 ID·V3 마이그레이션 번호 조율.
- 현장 담당 협업: 실제 관람 허용 위치·반경·정확도/측정 신선도. 서버 적용은 민섭.
- 민섭: 최종 RAG/콘텐츠 버전 대조·최근 대화 연결·실제 자료 회귀 결과.
- 원섭: 앱/음성 연결 결과. 배포 주소·TLS·실기기 네트워크는 추후 팀 통합.
- 신고·요약·도감 저장 전체 구현은 이 질문 API 인수 범위 밖이며 기존 PRD의 출시 필수 요구는 유지한다.

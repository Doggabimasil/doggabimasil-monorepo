# 앱·서버 연결 계약

서버용 RAG 패키지와 앱 질문 API의 연결 계약이다. 환경별 API 주소·콘텐츠·Firebase 인증·현장 설정을 주입하고 실제 기기에서 연결을 검증한다.

## 1. 연결 구조와 전달물

앱 → Spring 질문 API → 이 Python worker → 설정한 생성 공급자·OpenAI 임베딩(기본)·읽기 전용 SQLite 색인 순서다. 별도 Python HTTP 서버나 외부 벡터 DB를 추가하지 않는다.

| 받는 쪽 | 필요한 정보·파일 |
|---|---|
| 서버 | 이 `ai/` 코드, 서버 Python 경로, worker 경로, 비밀키 설정, 버전이 일치하는 콘텐츠 묶음 |
| 앱 | 환경별 API base URL, 공개 OpenAPI, 실제 siteId/storyId, 로그인·위치 입력, 상태별 표시·수신 확인 규칙 |
| 음성 담당 | 공개 API의 text/status/sources/voiceEligible와 현재 장소·이야기 정보. 음성 생성·재생과 기본 해설 제작은 별도 작업 |

평가 질문·기준 답변, 기록 재생용 모듈, 개인 공급자 프로필을 실행 의존성으로 전달하지 않는다. 공급자 키는 앱과 응답에 포함하지 않는다.

### 기본 단일 생성과 호환 경로

패키지 0.2.0의 기본값은 `RAG_PIPELINE=grounded-hybrid-v1`이다. OpenAI `gpt-6-luna`(Responses, store=false, reasoning none) 생성 1회와 `text-embedding-3-small` 768차원 임베딩 최대 1회를 사용한다. 기본 대체 공급자는 none이며 Gemini 키는 명시적으로 해당 공급자를 선택할 때만 필요하다. 실제 공급자 키는 서버 비밀설정에만 둔다.

현재 질문의 요구사항·지원 여부·인용·최대 3문장을 함께 생성한다. Responses가 commentary와 final_answer를 함께 보내면 명시된 최종 답변 하나만 사용하고, 최종 없음·중복·미완료·거절·잘못된 JSON은 실패로 처리한다. 실제 현재 anchor로 인용 선언을 보완하고 같은 주장의 별도 날짜 anchor를 연결하며, 다른 장소·버전·미검색 근거는 거절한다. 전승·숫자·현대 출처 해설·전체 15초 검사와 공급자 장애/근거 부족 구분을 유지한다. 첫 생성을 질문 정리 단계의 5초 제한으로 처리하지 않는다.

원질문과 최근 사용자 질문으로 의미 검색·한국어 BM25를 수행하고 벡터/어휘 각 12개 후보를 RRF로 합친다. 구어의 일반 검색 용어를 보완하며, 일반 설명의 한계를 직접 다루는 장소 문서를 최대 1개 보완할 수 있다. 최종 4개만 답변에 전달한다. 임베딩은 최대 1.5초를 기다리고 부분 기한 초과·통신 실패에는 같은 승인 색인의 BM25로 이어 간다. 전체 기한이 끝났으면 생성을 진행하지 않는다.

서버가 확인한 최근 대화 최대 3개를 별도 필드로 전달한다. 과거 답변은 검색어·역사 근거가 될 수 없고 인물 지칭을 해석하는 데만 쓴다. 모호하면 명확화를 요청하고 잘못된 앞 답변은 현재 근거로 정정한다. 현재 질문·세션 식별자·본인/신고 제외 검사는 서버가 책임진다.

`RAG_GENERATION_FALLBACK`은 기본 none이다. 다른 공급자로 대체를 명시하면 해당 공급자의 키가 필요하고 429·5xx·연결 실패·기한 내 시간 초과에만 생성 단계를 한 번 대체한다. 인증·형식·출처 오류는 대체하지 않는다. 단일 기본 생성은 실제 전송 1회, 대체를 켠 경우 최대 2회다. 알 수 없는 토큰 사용량은 null로 유지한다.

이전 planned 경로는 생성 2회, compact 경로는 PARTIAL 검사까지 최대 2회이며 최근 문맥은 미지원이다. 이전 경로를 선택할 때 서버 문맥 플래그는 false를 유지한다. 설정 변경만으로 계정 한도·서버 성능·실제 음성·현장·공개 승인이 해결되지는 않는다.

## 2. Spring 설정

기존 질문 API의 process gateway는 shell 없이 `[Python 실행 파일, worker_entry.py]`를 실행한다. 패키지를 설치한 뒤 다음 값을 서버에 지정한다.

- `AI_RAG_MODE=process`
- `AI_RAG_PYTHON`: 패키지를 설치한 가상환경 Python의 기존 절대 경로
- `AI_RAG_WORKER`: 이 묶음 `worker_entry.py`의 기존 절대 경로
- `AI_CONTENT_MANIFEST`: 검수 evidence manifest의 기존 절대 경로. Python의 `RAG_MANIFEST_PATH`와 동일 파일
- `AI_RAG_SUPPORTS_CONTEXT=true`: 0.2.0 기본 경로에서 서버의 검증된 최근 대화 전달을 활성화할 때 사용. 이전 경로·설치본은 false

기존 참고 어댑터의 `RAG_RUNTIME_DIR`·`RAG_ENGINE_FACTORY`는 이 worker에서 사용하지 않는다. 프로세스가 상속한 서버 환경에 RAG 경로·버전·실제 site/story·키 설정이 있어야 한다.

API 측에는 공통 Firebase verifier, 실제 회원/이야기 DB, 요청 fingerprint용 서버 비밀키, 승인된 현장 관람 지점 설정이 별도로 필요하다. 공급자 키와 fingerprint용 키는 용도가 다르다. 콘텐츠 manifest의 storyId와 실제 DB의 story_id/site_id 관계를 확인한다. 이 패키지는 DB 행·인증 어댑터·관람 좌표를 생성하지 않는다.

현재 Spring 질문 API는 일반 프로필에서 `approvedForProduction=true`인 manifest를 요구한다. Python의 내부 개발 override만 켜도 API의 승인 조건이 풀리지 않는다. 기존 `ai-demo` 프로필은 합성 인증·위치·이야기를 사용하는 별도 개발 환경이므로 실제 앱 연결의 완료 증거로 사용하지 않는다. 승인 값을 맞추기 위해 임의로 true로 변경하지 않는다.

## 3. Worker protocol v1

stdin은 UTF-8 JSON 한 개, 최대 64KiB다. 필드는 아래 7개뿐이다. UID·Firebase 토큰·기기 좌표는 Python에 전달하지 않는다.

| 필드 | 값 |
|---|---|
| protocolVersion | 정수 1 |
| requestId | 서버 요청 UUID |
| siteId / storyId | 설정·manifest와 같은 실제 장소·이야기 |
| question | 공백 정리 뒤 1~500자 사용자 질문 |
| recentTurns | 서버가 검증한 최대 3개 `{answerId, question, answer}`. 이전 경로는 빈 배열만 허용 |
| deadlineAt | 서버가 확정한 UTC 마감 시각 |

stdout은 최대 128KiB의 JSON 한 개다. 성공 시 `result`에는 `status`, `contentVersion`, `retrievedChunkIds`, `sentences`가 있다. 사실 문장의 `evidence`는 `{chunkId, anchorId}`로 구성하고 미지원 안내에는 evidence를 넣지 않는다. 제목·기관·URL·원문 발췌는 Spring이 같은 버전의 검수 manifest에서 채운다.

실패는 `result=null`, `error=AI_TIMEOUT / AI_PROVIDER_FAILED / AI_SOURCE_VALIDATION_FAILED / AI_CONTEXT_UNAVAILABLE` 중 하나다. `usage`에는 generationCalls·embeddingCalls·totalTokens를 넣는다. 호출 수는 전송 시도를 집계하며, 알 수 없는 사용량은 null로 남긴다. 토큰 수를 확인하지 못한 실패를 비용 0으로 추정하지 않는다. 원질문·프롬프트·내부 예외·키를 출력하지 않는다.

기본 단일 생성과 호환용 질문 정리 경로의 프롬프트·스키마는 별도로 버전 관리한다. 실행 순서·기한·사용량·입출력은 설치본과 합성 API 연결로 검증했다. 공급자가 토큰 사용량을 보내지 않은 호출을 포함하면 totalTokens=null을 유지한다.

### Protocol v2 — 질문 언어 (패키지 0.4.0)

한국어가 아닌 질문에 그 언어로 답하기 위한 확장이다. worker는 v1과 v2를 모두 받는다. v1 요청과 `language=ko` 요청, 그리고 한글로 쓴 질문은 지금까지와 같은 한국어 경로만 지나며 호출이 늘지 않는다.

| 필드 | 값 |
|---|---|
| protocolVersion | 정수 2 |
| language | `ko` 또는 등록된 답변 언어(현재 `en`, `zh-CN`) 중 하나(앱 언어). 그 밖의 값은 거절 |
| 나머지 6개 | v1과 같다. `recentTurns`의 question·answer에는 서버가 보관한 한국어 원문을 넣는다 |

`result`에는 v1의 네 필드에 다음이 더해진다.

| 필드 | 값 |
|---|---|
| language | 실제로 답한 언어. 앱 언어가 `en`이어도 한글 질문이면 `ko` |
| sourceQuestion | `language`가 `ko`가 아닐 때만. 한국어로 옮긴 질문 |
| sourceAnswer | `language`가 `ko`가 아닐 때만. 검증된 한국어 답(문장을 공백으로 이은 것) |

처리 순서는 ① 기호만 있는 입력·1인칭 위기 발화의 고정 답(모델 호출 없음) ② 질문을 한국어로 번역(`question_translation`) ③ 기존 한국어 경로 그대로 ④ 검증된 한국어 문장을 그 언어의 인물 말투로 옮김(`answer_localization`)이다. 문장 수·순서·종류·`evidence`는 한국어 결과와 같고 `text`만 바뀐다. 옮긴 글에서 한국어 답에 있던 이름·숫자가 빠지거나 없던 이름·숫자가 생기면 한 번 다시 시도하고, 그래도 맞지 않으면 `AI_SOURCE_VALIDATION_FAILED`로 끝낸다. 검증되지 않은 글은 반환하지 않는다.

- 번역 두 단계는 기존 생성 예산(논리 2회)과 별도로 단계마다 최대 2회 전송한다. `usage.providerCalls`에는 `question_translation`·`answer_localization` 단계가 추가되고 전체 전송 수는 최대 9회다. 서버의 호출 기록 검사는 이 두 단계 이름과 상한을 허용해야 한다.
- 전체 15초 기한은 그대로다. 첫 시도가 느리면 중간에 끊고 다시 보낸다. 공급자는 요청의 앞머리가 같으면 같은 장비로 보내므로, 번역 요청은 시도마다 앞머리를 다르게 붙여 느린 장비에 묶이지 않게 한다(2026-11-24 측정: 같은 요청이 6~8초 → 1.2초).
- 서버는 `sourceQuestion`·`sourceAnswer`를 요청 메모리에만 두었다가 같은 세션의 다음 질문 `recentTurns`에 넣는다. 지칭 해석과 검색이 한국어 사용자와 같은 조건으로 동작한다.
- 위기 발화의 고정 답은 어느 언어든 한국의 상담 전화(109)와 119를 안내한다. 방문객이 한국에 있기 때문이다.
- 한국어 경로의 답은 한글 문장이어야 한다. 방문객이 다른 언어로 답하라고 해서 모델이 그 언어로 답하면 v1·v2 모두 `AI_SOURCE_VALIDATION_FAILED`다. 다른 언어의 글은 언어 단계에서만 만든다.
- 언어마다 다른 것(인물 말투·고정 문장·용어 표기·글자 규칙)은 `_languages/<언어>.py`와 그 용어집에 둔다. 용어집에 그 언어의 표기가 없는 이름은 확인되지 않은 한자를 쓰지 않고 로마자로 적는다. 언어를 추가하는 절차는 [README](README.md)의 "답변 언어 추가"에 있고, 서버의 허용값·고정 문구·음성 지시문과 앱의 언어 표에도 같은 코드를 추가해야 한다.

## 4. 앱 호출과 수신 확인

내부 통합은 `front-develop`의 `kr.doggabi.masil` debug 앱을 사용한다. 실제 RAG 서버를 실행한 뒤 `python3 backend/scripts/connect_android.py`로 설정과 포트를 함께 연결한다. Windows/WSL과 재연결 안내는 [빠른 시작](../backend/HANDOFF-QUICKSTART.md#4-android-앱에-실제-서버-설정-넣기)을 따른다. 공통 API 주소와 질문 서버 설정이 없으면 구성 오류를 표시하며 자동 모의 응답은 사용하지 않는다.

공개 API 명세는 서버 코드와 함께 제공하는 OpenAPI를 기준으로 한다. 앱은 Python protocol을 직접 사용하지 않는다.

| 순서 | API | 앱의 처리 |
|---|---|---|
| 질문 | `POST /api/v1/ai/questions` | 실제 이야기·질문·새 clientRequestId·현재 contextId/chatSessionId·현재 위치·Firebase ID token 사용 |
| 조회 | `GET /api/v1/ai/questions/{requestId}` | 처리 상태 확인. 같은 전송의 재전송은 ID 유지 |
| 수신 | `POST /api/v1/ai/questions/{requestId}/receipts` | 현재 문맥에서 글자·출처를 기한 내 표시할 수 있을 때 deliveryId로 확정 |
| 취소 | `POST /api/v1/ai/questions/{requestId}/cancel` | 늦은 답을 표시·재생하지 않음 |
| 종료 | `POST /api/v1/ai/sessions/{chatSessionId}/close` | 이야기·계정 전환 시 세션 폐기. 탭/백그라운드 전환은 별도 정책 적용 |

고정된 테스트 토큰·UID·날짜·좌표·storyId를 앱 코드에 넣지 않는다. 실기기의 base URL은 해당 환경에서 접근 가능한 주소로 설정한다. 기본 0.2.0 경로는 서버가 확인한 최근 대화를 지원한다. 구형 실행 도구나 이전 경로를 사용하는 환경은 `recentTurns=[]`와 문맥 플래그 false를 유지한다.

`voiceEligible`은 음성 후보 여부다. 정상·부분 답변의 글자 표시와 질문 수신 확인은 음성 생성을 기다리지 않는다. 음성 시작·재개 때 현장·현재 이야기·전면 화면·단일 재생 조건을 별도로 확인한다. 답변 음성 API는 OpenAI를 기본으로 사용하며 정릉 coral·의릉 cedar·심우장 onyx를 장소별 설정으로 선택한다. 기본 해설 대본·음원과 실제 재생은 별도 검증한다.

### 대기와 기한 초과

PROCESSING에서는 대기 표시와 취소를 제공한다. 초기 안내는 ‘답변을 준비하고 있어요. 최대 15초까지 기다려 주세요.’, 6초 이상 기다리면 ‘답변이 조금 늦어지고 있어요.’를 보조 문구로 권장한다. 단일 대기 상태를 유지하며 최초 앱 전송부터 15초 기한은 폴링·탭 복귀·음성 준비로 연장하지 않는다.

기한이 지나면 ‘답변이 늦어져 기다리기를 종료했어요.’를 표시하고 늦은 글자·음성을 폐기한다. 서버의 원 작업 상태를 확인하며 대기 종료를 cancel API로 자동 변환하지 않는다. 명시적 취소의 CANCELLED는 현재 서버의 실패 재시도 대상과 다르다.

FAILED/TIMED_OUT/RESULT_UNAVAILABLE에서 재시도 자격과 retryable/retryAt을 확인한 뒤 사용자가 ‘다시 물어보기’를 선택하면 수동 1회만 전송한다. 새 clientRequestId와 최초 실패 requestId인 retryOfRequestId를 쓰고 같은 질문·site/story·context/session을 유지한다. 현재 위치·한도는 새 작업으로 다시 검사한다. 재시도 실패 뒤에는 질문 수정·새 전송을 제공하며 재시도의 재시도는 하지 않는다.

동일 작업의 응답 유실 확인은 기존 clientRequestId를 유지하고 새 생성과 구별한다. 정상 답변·부분 답변·근거 부족은 실패 재시도 대상이 아니다. 글자·출처를 표시할 수 있는 DELIVERY_PENDING에서 receipt를 보내며 음성 성공을 기다리지 않는다.

서비스 전 선택한 경로의 실제 앱 지연을 측정한다. 기본 grounded 경로는 생성 1회·임베딩 최대 1회다. 호환용 planned/compact 경로는 생성 최대 2회이며 공급자 대체는 명시적으로 활성화한 설정에서만 허용한다. 어느 경로에서도 앱·서버 15초 기한을 연장하지 않는다.

## 5. 전달 확정 전 남은 항목

- 질문 답변의 품질 평가와 패키지 설치·API 계약 검증 결과를 구분한다. 코드·자료 변경 시 해당 범위의 평가를 다시 확인한다.
- 실제 DB의 정릉 이야기 ID와 검수 콘텐츠 묶음을 연결한다. 현재 합성 매핑 묶음을 그대로 전달하지 않는다.
- 실행할 서버에서 설치·설정 차단·worker 입출력·호출 예산·기한과 정상/보류/잘못된 근거/시간 초과의 API 동작을 확인한다.
- 인증·현장 설정이 연결된 서버에서 앱의 글자·출처·차감·취소·늦은 응답·음성 연결을 확인한다.
- 자료 이용 조건·공개 범위와 승인, 의릉·심우장, 최근 대화는 완료 여부를 따로 관리한다.

## 도감 이야기 식별자

정릉 패키지의 이야기 ID는 앱·도감과 같은 `JEONGNEUNG-01`이다. `content-info.json`의 버전을 corpus·manifest·SQLite index/embed 버전에 함께 적용한다. 기존 내부 `integration-jeongneung-01` 세션·미리보기는 새 이야기로 변환하지 말고 종료 후 새 세션을 연다. 본문·근거·벡터는 변경하지 않았으며, 공개/권리 승인 false와 내부 개발 모드 요구는 유지한다. 같은 콘텐츠 manifest를 worker와 서버에 설정하고 별도 내부 DB의 canonical stories 행을 확인한다. 실제 회원 요약 저장은 공통 Firebase 인증 서버로 검증하며 guarded ai-demo 토큰은 회원 기능을 허가하지 않는다.

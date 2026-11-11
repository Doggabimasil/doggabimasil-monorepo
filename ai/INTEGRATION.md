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

### 선택 가능한 내부 지연 실험

기본 생성 공급자는 OpenAI GPT-6 Luna(Responses API), 임베딩은 OpenAI `text-embedding-3-small` 768차원이다. 서버에 `OPENAI_API_KEY` 또는 `OPENAI_API_KEY_FILE` 하나가 필요하다. Gemini 키는 해당 공급자를 명시적으로 선택했을 때만 필요하다. 개발자도 각자 발급받은 OpenAI 프로젝트 키를 쓴다. Gemini만으로 실행할 때는 `RAG_GENERATION_PROVIDER=gemini`를 명시한다. `RAG_OPENAI_MODEL=gpt-6-sol`로 Sol을 선택할 수 있고, 허용하지 않은 모델 ID는 차단한다. 기존 자료의 ID·본문·manifest와 768차원·Top 4·근거 검증은 유지하며 OpenAI에는 UID·토큰·좌표를 보내지 않는다. 키 파일은 저장소 밖의 본인 소유 일반 파일·0600이어야 한다. Responses 저장은 `store=false`, 추론 기본값은 `none`, 서비스 등급은 `default`다. Sol만 `RAG_OPENAI_REASONING=low`로 제한 비교할 수 있으며 이때 샘플링 온도를 별도 지정하지 않는다. 작은 자체 비교만으로 low를 기본값으로 바꾸지 않는다.

`RAG_GENERATION_FALLBACK`은 기본 `none`이다. 대체를 활성화하면 주 공급자와 다른 공급자여야 하고 해당 공급자의 키가 필요하다. 주 공급자의 429·5xx·시간 초과·연결 실패에만 해당 생성 단계를 다른 공급자로 한 번 바꾸며, 같은 공급자 재시도는 하지 않는다. 인증 오류·잘못된 응답·출처 검증 오류는 대체하지 않는다. 우선 호출은 질문 정리 최대 3초·답변 생성 최대 8초이고, 대체용으로 5초를 남긴다. `RAG_GENERATION_ORDER`는 서버 회로 차단기가 질문마다 넣는 값(`primary-first`/`fallback-first`)이다. 질문 임베딩이 실패하면 hybrid 검색은 같은 색인의 BM25 순위로 이어 간다. 두 생성 공급자가 모두 실패하면 기존 실패 안내를 반환한다.

최대 생성 전송은 4회, 임베딩은 1회다. 모든 시도를 사용량으로 집계하며 알 수 없는 토큰은 null로 남긴다. 원래 서버·앱 15초 기한, 수신 확인 이후 한 번만 차감, 취소·늦은 응답 폐기 규칙은 유지한다. 이 설정은 PRD의 서비스 정책을 변경하거나 공개 환경 사용을 승인한 것이 아니다. 합성 인증 개발 모드에서의 성공과 실제 Firebase·앱의 성공을 구분하고, 원격 AI 장애가 전혀 발생하지 않는다고 해석하지 않는다.

임베딩 모델을 바꾸면 기존 패키지를 그대로 검색하지 않는다. `python -m doggabi_rag.reembed /absolute/package/directory`로 벡터를 재생성하고 모델명·768차원·벡터 수·본문/manifest 무결성을 확인한다. 선별 37문서와 내부 확장 55/11/11문서 결과는 구분하며, 다중 장소는 서버 `AI_RAG_SITES`에 각 패키지 경로를 명시한다. 패키지 준비가 앱의 모든 장소 해설 공개나 콘텐츠 이용 승인을 뜻하지 않는다.

### 단일 생성·하이브리드 검색 선택 모드

`RAG_PIPELINE=compact-hybrid-v1`은 기본 `planned-v4`와 별도로 선택하는 구조다. 장소별 인물 말투로 3곳을 지원한다. 출시 품질 통과나 콘텐츠 공개 승인을 의미하지 않는다.

- 질문 정리용 AI 호출을 제거하고, 원질문을 설정한 임베딩 공급자(기본 OpenAI) 1회와 로컬 한국어 2·3글자 BM25에 함께 사용한다. 벡터·키워드 각 상위 12개 후보를 RRF로 합쳐 최종 Top 4만 사용한다. SQLite·768차원·검수 행 필터·콘텐츠 버전/본문 해시 검증은 유지한다.
- 답변 생성 1회에는 근거 문단·분류·답변 제한만 전달한다. 출력은 상태·최대 3문장·근거 anchor ID다. URL·출처 기관·제목·청크 ID는 모델이 만들지 않고 서버가 검수 매핑에서 채운다.
- 잘못된/중복 근거 ID, 전승 표시 누락, 상태 모순, 문장 수 초과는 실패로 처리한다. 부분 답변·자료 부족·안전 거절·명확화 요청 상태를 유지한다. 구조 검증이 문장별 의미 검수를 대신하지 않는다.
- 일반 답변·보류·거절은 기본 생성 1회·임베딩 1회다. 부분 답변 후보에는 아래의 관련성 검사 1회를 추가한다. 공급자 대체(`RAG_GENERATION_FALLBACK`)를 켜면 답변 생성·부분 답변 검사 각각 최대 1회 대체하여 일반 답변은 생성 전송 최대 2회, 부분 답변의 관련성 검사까지 수행하면 최대 4회다. 15초·수신 확인·한도·취소 규칙은 그대로다.
- 단독 인물 지칭(앞 대화 없이 ‘그분이 언제…’ 등)은 추측 답변 대신 명확화를 요청할 수 있다. 이 경로는 임베딩·생성을 호출하지 않고 출처도 만들지 않는다. 서버의 인증·현장 검사와 명확화 미차감 계약은 유지한다. 명시한 인물이나 새 문맥을 이해하는 전체 지칭 해결 기능의 완료를 뜻하지 않는다.
- 같은 출력 원소 안에서 단독 예/아니오 서두 뒤에 근거 문장이 이어지면 서두를 쉼표로 연결한다. 서로 다른 원소·근거를 합치거나 역사 내용을 추가하지 않는다. 실질 문장 최대 3개·근거 검증·전승 표시 검사는 유지한다.
- 현재 선택 모드의 프롬프트 버전은 `compact-hybrid-v2.3`이다. 근거 ID를 먼저 선택하도록 출력 필드 순서를 두고, 비교 대상마다 근거를 연결하며 인물에 맞지 않는 자칭·미확인 세부 사항을 보충하지 않도록 제한한다.
- 부분 답변 후보만 원질문과 사실 문장의 속성·대상·시점을 짧게 비교한다. 검사는 이미 검증한 사실 문장 index만 선택하며 새 역사 설명·출처는 만들지 않는다. 직접 답한 부분이 하나도 없으면 주변 사실을 빼고 근거 부족으로 안내한다. 질문의 일부를 직접 답하면 해당 문장과 기존 한계 안내만 유지한다.
- 관련성 검사의 공급자 장애·잘못된 JSON·시간 초과는 처리 실패다. 미검사 부분 답변을 대신 노출하거나 오류를 자료 부족으로 바꾸지 않는다. 같은 15초 기한·최대 2개 논리 생성 호출(답변 1+관련성 1)을 지킨다. 이 검사는 사실 정확성의 독립 검수나 전체 대화 문맥 지원을 뜻하지 않는다.
- 비교 문장에서 바로 앞 사실 문장의 대상을 다시 명시하면, 같은 답변에서 이미 선택한 근거 중 그 대상을 직접 포함하는 anchor를 함께 연결할 수 있다. 새 자료·이전 세션·선택하지 않은 근거는 추가하지 않으며 문장당 근거 최대 10개를 유지한다.
- 최근 대화는 아직 지원하지 않는다. 단일 생성으로 바꾸었다는 이유로 `AI_RAG_SUPPORTS_CONTEXT=true`로 설정하지 않는다.

공급자/모드 변경 뒤에는 설치한 패키지도 갱신해야 한다. 재현 시 모델·프롬프트·콘텐츠·색인 버전과 실제 호출 수를 기록하고, 개발 중 공개된 질문의 회귀 점수와 처음 보는 질문의 정확도를 구분한다. 앱 전체 지연과 worker 처리 시간을 별도로 측정한다.

## 2. Spring 설정

기존 질문 API의 process gateway는 shell 없이 `[Python 실행 파일, worker_entry.py]`를 실행한다. 패키지를 설치한 뒤 다음 값을 서버에 지정한다.

- `AI_RAG_MODE=process`
- `AI_RAG_PYTHON`: 패키지를 설치한 가상환경 Python의 기존 절대 경로
- `AI_RAG_WORKER`: 이 묶음 `worker_entry.py`의 기존 절대 경로
- `AI_CONTENT_MANIFEST`: 검수 evidence manifest의 기존 절대 경로. Python의 `RAG_MANIFEST_PATH`와 동일 파일
- `AI_RAG_SUPPORTS_CONTEXT=false`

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
| recentTurns | 현재 준비본은 빈 배열만 허용 |
| deadlineAt | 서버가 확정한 UTC 마감 시각 |

stdout은 최대 128KiB의 JSON 한 개다. 성공 시 `result`에는 `status`, `contentVersion`, `retrievedChunkIds`, `sentences`가 있다. 사실 문장의 `evidence`는 `{chunkId, anchorId}`로 구성하고 미지원 안내에는 evidence를 넣지 않는다. 제목·기관·URL·원문 발췌는 Spring이 같은 버전의 검수 manifest에서 채운다.

실패는 `result=null`, `error=AI_TIMEOUT / AI_PROVIDER_FAILED / AI_SOURCE_VALIDATION_FAILED / AI_CONTEXT_UNAVAILABLE` 중 하나다. `usage`에는 generationCalls·embeddingCalls·totalTokens를 넣는다. 호출 수는 전송 시도를 집계하며, 알 수 없는 사용량은 null로 남긴다. 토큰 수를 확인하지 못한 실패를 비용 0으로 추정하지 않는다. 원질문·프롬프트·내부 예외·키를 출력하지 않는다.

기본 질문 정리 경로와 선택형 단일 생성 경로의 프롬프트·스키마는 별도로 버전 관리한다. 실행 순서·기한·사용량·입출력은 설치본과 합성 API 연결로 검증했다. 공급자가 토큰 사용량을 보내지 않은 호출을 포함하면 totalTokens=null을 유지한다.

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

고정된 테스트 토큰·UID·날짜·좌표·storyId를 앱 코드에 넣지 않는다. 실기기의 base URL은 해당 환경에서 접근 가능한 주소로 설정한다. 최근 대화 지원이 완료되기 전 `recentTurns=[]`인 단일 질문만 이 준비본으로 처리할 수 있다.

`voiceEligible`은 음성 후보 여부다. 정상·부분 답변의 글자 표시와 질문 수신 확인은 음성 생성을 기다리지 않는다. 음성 시작·재개 때 현장·현재 이야기·전면 화면·단일 재생 조건을 별도로 확인한다. 답변 음성 API는 OpenAI를 기본으로 사용하며 정릉 coral·의릉 cedar·심우장 onyx를 장소별 설정으로 선택한다. 기본 해설 대본·음원과 실제 재생은 별도 검증한다.

### 대기와 기한 초과

PROCESSING에서는 대기 표시와 취소를 제공한다. 초기 안내는 ‘답변을 준비하고 있어요. 최대 15초까지 기다려 주세요.’, 6초 이상 기다리면 ‘답변이 조금 늦어지고 있어요.’를 보조 문구로 권장한다. 단일 대기 상태를 유지하며 최초 앱 전송부터 15초 기한은 폴링·탭 복귀·음성 준비로 연장하지 않는다.

기한이 지나면 ‘답변이 늦어져 기다리기를 종료했어요.’를 표시하고 늦은 글자·음성을 폐기한다. 서버의 원 작업 상태를 확인하며 대기 종료를 cancel API로 자동 변환하지 않는다. 명시적 취소의 CANCELLED는 현재 서버의 실패 재시도 대상과 다르다.

FAILED/TIMED_OUT/RESULT_UNAVAILABLE에서 재시도 자격과 retryable/retryAt을 확인한 뒤 사용자가 ‘다시 물어보기’를 선택하면 수동 1회만 전송한다. 새 clientRequestId와 최초 실패 requestId인 retryOfRequestId를 쓰고 같은 질문·site/story·context/session을 유지한다. 현재 위치·한도는 새 작업으로 다시 검사한다. 재시도 실패 뒤에는 질문 수정·새 전송을 제공하며 재시도의 재시도는 하지 않는다.

동일 작업의 응답 유실 확인은 기존 clientRequestId를 유지하고 새 생성과 구별한다. 정상 답변·부분 답변·근거 부족은 실패 재시도 대상이 아니다. 글자·출처를 표시할 수 있는 DELIVERY_PENDING에서 receipt를 보내며 음성 성공을 기다리지 않는다.

서비스 전 선택한 경로의 실제 앱 지연을 측정한다. 기본 경로는 생성 최대 2회, 선택 경로는 일반 답변 1회·부분 답변 관련성 검사 포함 최대 2회이며 임베딩은 최대 1회다. 자동 대체는 위의 명시적 로컬 실험 설정에서만 허용한다. 어느 경로에서도 앱·서버 15초 기한을 연장하지 않는다.

## 5. 전달 확정 전 남은 항목

- 질문 답변의 품질 평가와 패키지 설치·API 계약 검증 결과를 구분한다. 코드·자료 변경 시 해당 범위의 평가를 다시 확인한다.
- 실제 DB의 정릉 이야기 ID와 검수 콘텐츠 묶음을 연결한다. 현재 합성 매핑 묶음을 그대로 전달하지 않는다.
- 실행할 서버에서 설치·설정 차단·worker 입출력·호출 예산·기한과 정상/보류/잘못된 근거/시간 초과의 API 동작을 확인한다.
- 인증·현장 설정이 연결된 서버에서 앱의 글자·출처·차감·취소·늦은 응답·음성 연결을 확인한다.
- 자료 이용 조건·공개 범위와 승인, 의릉·심우장, 최근 대화는 완료 여부를 따로 관리한다.

## 도감 이야기 식별자

정릉 패키지의 이야기 ID는 앱·도감과 같은 `JEONGNEUNG-01`이다. `content-info.json`의 버전을 corpus·manifest·SQLite index/embed 버전에 함께 적용한다. 기존 내부 `integration-jeongneung-01` 세션·미리보기는 새 이야기로 변환하지 말고 종료 후 새 세션을 연다. 본문·근거·벡터는 변경하지 않았으며, 공개/권리 승인 false와 내부 개발 모드 요구는 유지한다. 같은 콘텐츠 manifest를 worker와 서버에 설정하고 별도 내부 DB의 canonical stories 행을 확인한다. 실제 회원 요약 저장은 공통 Firebase 인증 서버로 검증하며 guarded ai-demo 토큰은 회원 기능을 허가하지 않는다.

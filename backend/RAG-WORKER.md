# RAG worker protocol v1

Spring Boot가 설정된 실행 파일과 스크립트를 shell 없이 실행하고 stdin JSON1개를 보내며 stdout JSON1개를 받는다. API에는 별도 Python HTTP 서버나 새 벡터 DB가 필요하지 않다. 모든 작업은 서버의15초 기한 안에서 끝나야 한다. stderr는 사용자 원문·키 유출을 막기 위해 API 로그에 합치지 않는다.

## 입력

```json
{
 "protocolVersion":1,
 "requestId":"11111111-1111-4111-8111-111111111111",
 "siteId":"JEONGNEUNG",
 "storyId":"actual-story-id",
 "question":"사용자 확정 질문",
 "recentTurns":[{"answerId":"prior-answer-id","question":"서버가 보유한 이전 질문","answer":"이전 답변"}],
 "deadlineAt":"2026-11-03T00:00:15.000Z"
}
```

UID·로그인 토큰·위치는 전달하지 않는다. recentTurns는 서버가 본인·현재 이야기/세션·수신 완료·신고 제외를 검증해 만든 문맥이다. 역사적 사실 근거가 아니다.

## 출력

```json
{
 "protocolVersion":1,
 "result":{
   "status":"ANSWERED",
   "contentVersion":"approved-content-version",
   "retrievedChunkIds":["chunk-1"],
   "sentences":[
     {"kind":"fact","text":"검수 근거에 맞는 한 문장입니다.",
      "evidence":[{"chunkId":"chunk-1","anchorId":"anchor-1"}]}
   ]
 },
 "error":null,
 "usage":{"generationCalls":2,"embeddingCalls":1,"totalTokens":1234}
}
```

- result.status는 ANSWERED/PARTIAL/INSUFFICIENT_EVIDENCE/REFUSED/NEEDS_CLARIFICATION이다. facts/limitations는 sentences의 kind로 구분하며 합계 최대3문장이다.
- ANSWERED는 fact만, PARTIAL은 fact와limitation, 다른 세 상태는limitation만 반환한다.
- 현재 장소·콘텐츠 버전의 실제 검색 chunk ID는 중복 없이 최대4개다. fact는 이 목록에 포함된 검수 chunk/anchor만 인용한다.
- limitation에는 evidence를 붙이지 않는다. API가 미지원 부분을 안전한 고정 안내로 렌더링한다.
- 모델이 출처 ID·제목·기관·URL·근거 발췌를 생성해 반환하지 않는다. API가 검수 manifest에서 채운다.
- 처리 실패는 result=null, error=AI_TIMEOUT/AI_PROVIDER_FAILED/AI_PROVIDER_UNAVAILABLE/AI_PROVIDER_RATE_LIMITED/AI_SOURCE_VALIDATION_FAILED/AI_CONTEXT_UNAVAILABLE 중 하나다. 내부 예외·프롬프트·토큰·원문 로그를 error에 넣지 않는다.
- 실제 공급자 사용량은 usage에 기록한다. 불명은 null이며0으로 추정하지 않는다. stdout은128KiB 이하, 추가 텍스트나 두 번째 JSON은 금지한다.
- 출처/문장 의미 검증은 RAG 쪽에서도 수행한다. API의 ID/형식 검증만으로 역사적 사실의 정확성을 판정하지 않는다.

## 검수 manifest

아래는 구조 설명용 합성 예시이며 운영 승인본이 아니다.

```json
{
 "version":"synthetic-example",
 "approvedForProduction":false,
 "stories":{"actual-story-id":"JEONGNEUNG"},
 "sources":{"source-1":{"title":"자료 제목","publisher":"발행 기관","url":"https://example.org/source"}},
 "chunks":{"chunk-1":{
   "siteId":"JEONGNEUNG","storyId":"actual-story-id",
   "anchors":{"anchor-1":{"text":"검수한 짧은 근거 구절","sourceIds":["source-1"]}}
 }}
}
```

원본 document/source/chunk/anchor ID와 버전을 보존한다. API는 이 파일을 시작 시 읽어 같은 버전의 worker 결과만 수용한다. 실제 자료는 사용 조건과 공개 범위를 확인해 별도로 전달한다. 전체 평가 풀·개인 수령본을 이 PR에 포함하지 않는다.

## 설치형 Python worker 연결

서버가 실행할 기본 진입점은 [ai/worker_entry.py](../ai/worker_entry.py)다. [설치 안내](../ai/README.md)에 따라 패키지를 설치한 뒤 아래 환경변수를 지정한다. [전체 서버·앱 연결 계약](../ai/INTEGRATION.md)을 함께 따른다.

- AI_RAG_MODE=process
- AI_RAG_PYTHON: 패키지를 설치한 가상환경 Python의 절대 경로
- AI_RAG_WORKER: 저장소 ai/worker_entry.py의 절대 경로
- AI_CONTENT_MANIFEST: 검수 manifest 절대 경로. RAG_MANIFEST_PATH와 동일 파일
- AI_RAG_SUPPORTS_CONTEXT=false
- RAG_INDEX_PATH / RAG_CORPUS_PATH / RAG_CATALOG_PATH / RAG_MANIFEST_PATH: 같은 버전 콘텐츠의 절대 경로
- RAG_SITE_ID / RAG_STORY_ID / RAG_CONTENT_VERSION: 실제 API·manifest와 일치하는 장소·이야기·버전
- OPENAI_API_KEY 또는 OPENAI_API_KEY_FILE: 기본 생성·임베딩 서버 비밀설정. 앱·로그·Git에 값을 넣지 않음

### 공급자 장애 대응

- 기본 구성: 답변 생성은 OpenAI(`RAG_GENERATION_PROVIDER=openai`, `gpt-6-luna`), 임베딩은 OpenAI(`text-embedding-3-small`, 768차원)다. 기본 대체 공급자는 없다. 기존 Gemini 벡터는 `python -m doggabi_rag.reembed /absolute/package/directory`로 재생성한 뒤 사용한다.
- 키 관리: OpenAI 키는 팀 프로젝트(doggabimasil)에서 **사람별·서버별로 따로** 발급한다. 키를 채팅·노션·저장소로 공유하지 않고, 유출되거나 그만 쓰면 그 키만 삭제한다. Gemini만으로 실행할 때는 `RAG_GENERATION_PROVIDER=gemini`를 명시한다.
- `RAG_GENERATION_FALLBACK`: 기본 `none`. 명시적으로 다른 공급자를 선택할 때만 활성화한다. 주 공급자(`RAG_GENERATION_PROVIDER`)와 다른 공급자여야 한다. 서버의 회로 차단기는 `AI_PROVIDER_PRIMARY`(미지정 시 `RAG_GENERATION_PROVIDER`)를 주 공급자로 본다. 지정하면 같은 질문의 15초 안에서 주 공급자가 429·5xx·시간 초과·연결 실패일 때만 대체 공급자로 1회 바꾼다. 같은 공급자 재시도는 하지 않으며 인증 오류·출력 검증 실패는 바꾸지 않는다. 대체 시도도 생성 시도로 월 한도에 포함한다.
- 주 공급자 대기 상한은 계획 3초·답변 8초이며 대체용으로 5초를 남긴다.
- `RAG_GENERATION_ORDER`는 서버가 질문마다 넣는다. 주 공급자가 연속 장애(기본 3회)나 429를 내면 서버의 회로 차단기가 일정 시간(30초·429는 60초) `fallback-first`를 넘겨 대체 공급자를 먼저 쓴다. 직접 지정하지 않는다.
- 질문 임베딩이 실패하면 hybrid 검색 경로는 같은 검수 색인의 BM25 순위로 이어 간다(`embeddingFallback: true`). 임베딩 대기 상한은 5초다.
- 서버는 `AI_PROVIDER_QUESTIONS_PER_MINUTE`·`AI_PROVIDER_QUESTIONS_PER_DAY`로 전체 질문 접수를 제한한다(기본 6/분·200/일, 서버 1대 기준). 이는 질문당 생성 최대 2회를 고려한 보수적인 서버 설정이며 OpenAI 계정의 실제 RPM·TPM·일 한도나 사용 가능한 잔액을 뜻하지 않는다. 계정 한도와 트래픽을 확인한 뒤 환경변수로 조정한다.

### 여러 장소 동시 제공

정릉·의릉·심우장을 서버 1대로 제공할 때는 위의 AI_CONTENT_MANIFEST와 RAG_* 대신 AI_RAG_SITES에 장소별 콘텐츠 폴더 지도를 지정한다.

```json
{"JEONGNEUNG": "/abs/content/jeongneung", "UIREUNG": "/abs/content/uireung"}
```

각 폴더에는 content-info.json(siteId·storyId·contentVersion·files)과 index·corpus·catalog·manifest가 있어야 한다. 서버는 시작할 때 장소·이야기·버전 일치와 폴더 밖 경로를 검사하고, 질문마다 해당 장소의 RAG_* 값만 worker에 넘긴다. 지도에 없는 장소의 질문은 AI_CONTENT_NOT_READY다. 장소별 인물 말투는 ai/src/doggabi_rag/_site_profile.py와 AiSiteWording을 함께 맞춘다.

설치형 worker는 요청 메모리 캐시만 사용하고, 임의 런타임 폴더나 factory 설정을 로드하지 않는다. 최근 대화는 아직 미지원이며 비어 있지 않은 문맥은 AI_CONTEXT_UNAVAILABLE로 차단한다.

### 이전 factory 어댑터

[integrations/rag_worker.py](integrations/rag_worker.py)는 별도 런타임을 명시적으로 연결해야 하는 경우의 호환 어댑터다. RAG_RUNTIME_DIR와 RAG_ENGINE_FACTORY를 모두 지정해야 하며, 저장소에 없는 모듈을 기본값으로 가정하지 않는다. 해당 런타임의 캐시 인터페이스와 문맥 지원은 별도 검증 대상이다. 설치형 worker와 설정을 혼용하지 않는다.

## 콘텐츠 묶음 생성·검사

`integrations/content_package.py`는 정규화한 corpus JSON·검수 anchor catalog·실험 SQLite를 읽기 전용으로 대조해 API용 evidence.json과 validation.json을 만든다. RAG 품질 개선이나 임베딩 재생성은 하지 않는다. 기존 문서/source/chunk/anchor ID를 유지하고 입력 자료·DB를 수정하지 않는다.

```sh
python3 integrations/content_package.py \
  --corpus /absolute/path/corpus.json \
  --catalog /absolute/path/evidence-catalog.json \
  --index /absolute/path/index.sqlite3 \
  --story-map /absolute/path/story-map.json \
  --output-dir /absolute/path/new-content-package
```

story-map은 `{"JEONGNEUNG":"confirmed-story-id"}`처럼 선택한 장소의 **명시적** 이야기 ID를 지정한다. 장소 이름에서 실제 stories ID를 추측하지 않는다. 데모 검사는 demo-jeongneung-story를 쓰며 실제 DB 시드로 승격하지 않는다. 의릉/심우장은 해당 검수 corpus/catalog/index가 준비된 후 별도 매핑한다.

검사 대상은 corpus/index 버전, 문서 본문 SHA-256, 장소 일치, chunk 본문/검수 시각, 768차원 little-endian float32의 유효성, 단일 임베딩 모델/버전, 직접 열어 확인한 출처 URL과 메타데이터, anchor/source 연결이다. catalog의 locator anchor는 별도 검수한 배경 근거이며 chunk 본문의 직접 인용으로 취급하지 않는다. 이 도구는 기존 검수 기록을 대조할 뿐 원문을 새로 열어 사실·사용 조건을 재검증하지 않는다.

결과는 항상 approvedForProduction=false다. 기술 정합성 통과는 콘텐츠 사용 승인이나 RAG 품질 통과가 아니다. 실제 콘텐츠의 공개 범위·사용 조건·검수 담당 승인과 실제 stories 관계를 별도로 확인해야 한다. 신규 출력 폴더만 허용해 과거 검수 결과를 덮어쓰지 않는다. 수령 자료/평가 정답/검수 결과/실제 manifest는 개인 폴더에서 관리하고 필요 범위를 확인하기 전 Git에 올리지 않는다.

## 공급자 지연·장애 구분

- 한 worker의 질문 정리·임베딩·최종 답변 호출은 같은 검증된 HTTPS 연결을 재사용한다. 질문 사이의 연결·질문 벡터·답변 캐시는 만들지 않는다. 전송 실패를 자동 재생성하거나 다른 모델로 바꾸지 않는다.
- 공급자 HTTP 500/502/503/504는 `AI_PROVIDER_UNAVAILABLE`, 429는 `AI_PROVIDER_RATE_LIMITED`로 구분한다. 앱 사용자 자신의 질문 한도 초과·자료 부족과 구분하며, 실패 시 미차감과 사용자 선택 재시도 1회 정책은 유지한다.
- `usage.providerCalls`는 선택적 내부 계측이다. 기본 호출 예산에서는 최대 3개이며, 명시적으로 허용한 내부 공급자 대체 실험은 최대 5개다. `stage`(planning/embedding/answer), `elapsedMs`, `httpStatus`(없으면 null), `outcome`(response_received/api_failed/invalid_response/transport_failed/timeout), `connectionReused`를 기록한다.
- 선택적 `phaseTimings`는 `connect`·`send`·`headers`·`body`별 0~30,000ms 정수다. `connect`에는 DNS·TCP·TLS·인증서 준비가 포함되고, `headers`는 응답 헤더 수신까지의 대기이므로 공급자의 순수 추론 시간과 동일하지 않다. 단계끼리 중복 합산하지 않는다.
- 통신·응답 실패 시 `failurePhase`(connect/send/headers/body)와 `failureKind`(dns/certificate/tls/timeout/reset/refused/disconnected/http_protocol/io/invalid_response)를 함께 기록할 수 있다. 값은 고정 분류만 허용하며 원문 예외 메시지를 기록하지 않는다. DNS·인증서 실패와 HTTP 429·503은 구분한다. 연결 제한 시간 초과는 전체 15초 만료와 구분하되, 자동 재전송·추가 차감은 하지 않는다.
- 서버는 전체 계측 필드·값을 검증한 뒤 운영 계측으로 남기고 앱 답변에는 노출하지 않는다. 질문·답변·키·토큰·UID·원문 오류 메시지를 포함하지 않는다. 이전 worker 계측도 허용하지만, 새 선택 필드를 보내는 worker는 이 필드를 허용하는 서버와 함께 반영한다. 이전 서버에 새 worker만 교체하면 엄격한 필드 검증에서 거부된다.
- 새 worker를 설치할 때 서버의 가상환경에 패키지를 다시 설치한다. 소스 변경만으로 이미 설치된 worker가 바뀐 것으로 판단하지 않는다. 제한된 실측 결과를 100회·동시 3요청의 p95 목표 통과로 간주하지 않는다.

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
- 처리 실패는 result=null, error=AI_TIMEOUT/AI_PROVIDER_FAILED/AI_SOURCE_VALIDATION_FAILED/AI_CONTEXT_UNAVAILABLE 중 하나다. 내부 예외·프롬프트·토큰·원문 로그를 error에 넣지 않는다.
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

## 현재 Python 참고 어댑터

[integrations/rag_worker.py](integrations/rag_worker.py)는 별도 RAG 런타임의 factory를 로드한다. 다음 환경 변수를 사용한다.

- RAG_RUNTIME_DIR: RAG 모듈이 있는 절대 경로
- RAG_ENGINE_FACTORY: 기본 question_planner:local_engine
- RAG_SITE_ID / RAG_STORY_ID / RAG_CONTENT_VERSION: 실제 API/manifest와 일치할 값
- RAG 런타임이 사용하는 공급자 자격증명은 기존 안전한 설정으로 로드한다. 이 어댑터에 키를 하드코딩하지 않는다.

현재 engine.answer(question)의 LOCAL_RESULT_READY 출력과 검수 citations를 protocol v1으로 변환한다. answer에 recent_turns 인자가 없으면 문맥을 조용히 무시하지 않고 AI_CONTEXT_UNAVAILABLE로 반환한다. 실제 지원이 검증된 뒤에만 AI_RAG_SUPPORTS_CONTEXT=true를 설정한다.

현재 실험용 EmbeddingCache의 directory/write_json 인터페이스를 사용하는 런타임에서는 해당 프로세스 안에서만 영구 쿼리 캐시 쓰기를 비활성화한다. RAG 소스 파일·기존 평가 캐시는 수정하지 않으며 거절 후보 원문 저장도 끈다. 다른 캐시 구현은 API용 메모리 캐시 어댑터를 먼저 제공해야 한다. 런타임 내부의 추가 로그/파일 쓰기는 해당 RAG 모듈에서도 금지해야 한다.

참고 어댑터는 현재 정릉 실험 런타임 연결용이다. 코드/manifest/worker protocol의 호환성과 최근 대화 지원은 클로드 쪽 최종 RAG 결과와 대조한다. 이 파일로 RAG 모델·프롬프트·Top4·자료 평가 규칙을 변경하지 않는다.

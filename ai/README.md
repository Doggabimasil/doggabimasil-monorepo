# 도깨비마실 RAG 서버 런타임

정릉·의릉·심우장의 승인 자료에서 현재 이야기의 근거를 검색하고 인물 말투의 답변과 근거 ID를 반환한다. 앱 → Spring 질문 API → 설치형 Python worker 구조다. 운영 인수는 [AI 런타임 인계](../docs/handoffs/ai-runtime.md), HTTP·설정은 [연결 계약](INTEGRATION.md), 평가 산식은 [품질 기준](QUALITY.md)을 따른다.

## 기본 구성 — 패키지 0.2.0

| 항목 | 값 |
|---|---|
| 범위 | worker 1개당 현재 장소·이야기 1개. 서버가 3곳 패키지를 선택 |
| 생성 | OpenAI `gpt-6-luna`, Responses `store=false`, reasoning none, 생성 1회 |
| 검색 | OpenAI `text-embedding-3-small` 768차원 + 한국어 BM25·RRF, 최종 4개 |
| 기본 경로 / 프롬프트 | `grounded-hybrid-v1` / `grounded-hybrid-v1.7` |
| 최근 문맥 | 서버가 검증한 최대 3개 질문·답변, 지칭 해석에만 사용 |
| 질문 언어 (0.4.0) | protocol v2의 `language`가 `en`·`zh-CN`이고 질문이 한글이 아니면 질문을 한국어로 옮겨 같은 경로로 답한 뒤, 검증된 한국어 문장을 그 언어의 인물 말투로 옮김. 한국어 요청은 호출·동작이 그대로 |
| 기한 | 서버 마감 시각과 전체 15초 중 빠른 시각, 자동 재시도 없음 |
| 임베딩 대기 | 최대 1.5초. 실패·부분 기한 초과는 같은 승인 색인의 BM25로 이어 감 |
| 출력 | 최대 3문장·상태·현재 근거 ID·실제 호출 사용량 |
| 대체 공급자 | 기본 `none`. 명시적으로 켜면 용량 장애에만 한 번 대체 |
| 개인정보 | UID·토큰·좌표는 worker에 전달하지 않음. 질의·문맥은 요청 메모리만 사용 |

중간 commentary가 아니라 명시된 최종 Responses 메시지만 검증·표시한다.

영어·중국어(간체) 답변은 별도 자료나 별도 프롬프트로 만들지 않는다. 검수된 한국어 자료와 한국어 검증이 유일한 기준이고, 언어 단계(`_lang.py`)는 그 앞뒤에서 질문과 문장만 옮긴다. 옮긴 글은 이름·숫자가 한국어 답과 같은지 검사하고, 맞지 않으면 실패로 끝낸다. 인물별 말투·고정 문장은 `_lang_voice.py`, 인명·지명·옛 용어의 표기는 `_lang_glossary.py`에 있다. 요청·응답 형식은 [연결 계약](INTEGRATION.md)의 protocol v2를 따른다.

질문 정리 호출을 생략하고 한 번의 생성에서 요구사항·지원 여부·인용·문장을 함께 만든다. 실제 인용에 쓰인 현재 anchor로 중복 선언을 보완하고, 같은 주장에 속한 날짜 근거가 따로 있으면 그 anchor를 연결한다. 존재하지 않거나 다른 장소·버전의 근거는 사용할 수 없다. 전승 비교의 짧은 총평은 같은 근거 항목의 한정 설명과 연결할 수 있지만, 독립적인 전승 단정을 합쳐 감추지는 않는다.

구어를 검색 용어로 연결할 때 날짜·인물·평가 정답을 생성하지 않는다. 일반 자료가 현재 장소의 특정 속성을 확정하지 못한다고 명시하면 해당 주제를 직접 다루는 승인 문서를 최대 1개 보완한다. 이 문서도 최종 4개와 출처 검사를 거친다. 후보에는 원래 벡터·키워드 각 12개 외에 이 보완 문서가 포함될 수 있다.

## 설치

Python 3.11 이상, POSIX 서버(Linux/macOS)와 정상 시스템 CA가 필요하다. 별도 벡터 서버나 Python HTTP 서버는 추가하지 않는다.

```sh
python3 -m venv .venv
.venv/bin/python -m pip install ./ai
```

wheel로 인수했다면 `pip install --force-reinstall --no-deps`로 같은 가상환경에 `doggabi_rag-0.2.0-py3-none-any.whl`을 설치한다. 운영 서버에서는 [deploy/](deploy/README.md)의 `install_runtime.sh`·`check_runtime.py`·`seed_stories.py`가 설치·사전 점검·이야기 행 등록을 순서대로 처리한다. `AI_RAG_PYTHON`은 가상환경의 `bin/python` 경로를 그대로 쓰고 realpath로 풀지 않는다. Python과 Spring이 `.env` 파일을 자동으로 읽지는 않는다. [.env.example](.env.example)의 값을 서비스 환경으로 주입하며 실제 키·경로는 Git과 앱에 넣지 않는다. `OPENAI_API_KEY` 또는 저장소 밖 서비스 사용자 소유·0600·비심볼릭 일반 파일의 `OPENAI_API_KEY_FILE` 하나를 쓴다. 기본 생성·임베딩에 Gemini 키는 필요하지 않다.

읽기 전용 index·corpus·catalog·manifest와 `content-info.json`이 같은 장소·이야기·버전이어야 한다. 별도 승인된 운영 묶음은 정릉 55·의릉 11·심우장 11문서다. 저장소의 선별 37문서와 구분하고 실제 자료·전체 평가 풀을 일괄 커밋하지 않는다. `RAG_ALLOW_UNAPPROVED_CONTENT=false`를 유지한다. 새 자료의 운영 승인과 기존 자료의 재색인은 다르다.

다른 모델의 색인은 `python -m doggabi_rag.reembed /absolute/package/directory`로 재생성한다. 본문·근거 ID·사용 승인값을 보존하고 OpenAI 모델·768차원·벡터 수·해시를 확인한다. 이 명령이 운영 승인을 부여하지는 않는다.

## 문맥과 이전 경로

현재 질문은 그대로 답변 대상으로 유지한다. 이전 질문은 검색 보조, 이전 답변은 지칭 해석용으로만 전달하며 어떤 이전 생성문도 역사적 출처가 될 수 없다. 잘못된 앞 답변은 현재 근거로 정정한다. 문맥이 없거나 앞 대화의 여러 인물 중 대상을 정할 수 없으면 명확화를 요청한다. 서버의 본인·같은 세션/이야기·수신 완료·신고 제외 검사는 별도 계약이다.

서버가 이 설치본을 사용하는 것을 확인한 후 `AI_RAG_SUPPORTS_CONTEXT=true`로 활성화할 수 있다. 기존 실행 도구의 false는 호환 가능한 보수 설정이다. 이전 `planned-v4`, `planned-hybrid-v1`, `compact-hybrid-v1`, `compact-lexical-v1`은 명시적으로 선택할 수 있으나 최근 문맥을 지원하지 않는다. 이전 경로로 되돌릴 때는 서버 문맥 지원 플래그도 false로 맞춘다. compact 경로는 PARTIAL의 관련성 검사 때문에 생성이 최대 2회이며 기본 경로와 다르다.

## 검증

```sh
python -m unittest discover -s ai/tests -v
```

소스와 별도로 설치한 wheel도 격리 모드에서 검사한다. 형식·근거 ID 검사는 사실 정확성·질문의 필수 내용·사람 교차 검수를 대신하지 않는다. 고정 개발 문항, 실제 공급자 실패, 100회 지연, 앱 글자/첫 음성, 실제 현장, 공개 서버 배포를 구분한다. worker p95만으로 Q05·Q06이나 운영 공개를 통과 처리하지 않는다.

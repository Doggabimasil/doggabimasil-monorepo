# 도깨비마실 RAG 서버 런타임

정릉의 검수 자료를 검색해 답변과 근거 ID를 반환하는 Python 패키지다. Spring 서버가 내부 worker로 실행하며, 앱은 Spring의 질문 HTTP API를 호출한다. 서버에 공급자 키와 자료 색인을 두고 인물 음성·기본 해설 제작은 별도 기능으로 연결한다.

## 유지한 처리 구성

| 항목 | 값 |
|---|---|
| 지원 범위 | 정릉(`JEONGNEUNG`), 설정한 이야기 1개(내부 연결/운영 매핑 구분) |
| 프롬프트 | `jeongneung-grounded-v4.12-persona-sageuk` (v4.11 구조 유지, 답변 문체만 신덕왕후 1인칭 사극체) |
| 생성 | `gemini-3.5-flash-lite`, 질문 정리 1회 + 답변 최대 1회, temperature 0 |
| 검색 | `gemini-embedding-2`, 768차원, 현재 장소 SQLite 코사인 Top 4 |
| 질의 형식 | `task: question answering \| query: …` |
| 기한 | 서버가 보낸 마감 시각과 전체 15초 중 빠른 시각 |
| 출력 | 최대 3문장, 근거 ID, 상태, 실제 호출 사용량 |
| 쿼리 캐시 | 요청 프로세스의 메모리에서만 유지, 파일에 쓰지 않음 |
| 재시도 | 자동 재시도 없음 |
| 최근 대화 | 미지원. 비어 있지 않은 문맥은 `AI_CONTEXT_UNAVAILABLE`로 거부 |

최근 대화 지원은 PRD의 후속 요구사항이다. 지원 여부가 확인되기 전 `AI_RAG_SUPPORTS_CONTEXT=false`를 유지한다. 정릉 이외의 자료와 인물 말투를 이 준비본이 지원한다고 취급하지 않는다.

## 구성

```text
ai/
  pyproject.toml
  .env.example
  worker_entry.py
  README.md
  INTEGRATION.md
  src/doggabi_rag/
    settings.py       # 명시적인 서버 설정과 콘텐츠 일치 검사
    provider.py       # 비밀키 로드, 기한/호출 상한, 공급자 통신
    worker.py         # Spring stdin/stdout protocol v1
    _planner.py       # v4.11 질문 정리와 답변 연결
    _contract.py      # 답변 스키마, 근거 연결, 형식 검증
    _engine.py        # 질문 처리와 전체 기한
    _retrieval.py     # 요청 메모리 캐시와 검색
    _index.py         # SQLite 읽기 전용 검색
```

정릉 내부 연결용 선별 콘텐츠를 저장소에 포함한다. 실행 코드와 콘텐츠 버전을 함께 관리하고, 운영에 사용할 콘텐츠는 공개 범위·이용 조건과 승인을 별도로 확인한다.

## 수요일 내부 앱 연결

정릉 선별 자료·색인은 [content/jeongneung/](content/jeongneung/)에 있다. 자료 수집·보강은 민섭·예림이며 내부 연결 전용이다. [원섭 빠른 시작](../backend/HANDOFF-QUICKSTART.md)의 실행 도구가 전용 DB·경로·개발 설정을 준비한다. 실제 자료 사용 범위와 운영 승인은 구분하며 비밀키는 서버 환경에만 주입한다.

## 설치와 설정

POSIX 서버 환경(Linux/macOS), Python 3.11 이상과 정상적인 시스템 CA 인증서가 필요하다. 공급자 HTTPS 통신은 Python 표준 라이브러리를 사용하며 한 질문의 호출 사이에서 TLS 연결을 재사용한다. 설치에 사용한 Python과 Spring의 `AI_RAG_PYTHON`은 같은 가상환경을 가리켜야 한다. 환경별 실행 검증 결과는 해당 변경의 검증 기록에서 관리한다.

저장소의 `ai/`에서 가상환경을 만든 뒤 패키지를 설치한다.

```sh
python3 -m venv .venv
.venv/bin/python -m pip install .
```

패키지 설치 뒤 서버의 환경변수로 [.env.example](.env.example)의 항목을 설정한다. Python과 Spring이 `.env` 파일을 자동으로 읽는 구성은 아니다. 실제 값은 서버의 비밀설정·프로세스 환경으로 전달한다. 키를 셸 명령 인자·Git·앱 설정에 넣지 않는다. 파일로 키를 주입하면 모든 Git 저장소 밖의 일반 파일이어야 하며 서비스 사용자 소유·권한 0600·비심볼릭 링크 조건을 충족해야 한다. 파일 대신 `GEMINI_API_KEY` 직접 주입도 지원한다.

필수 데이터는 읽기 전용 SQLite 색인, corpus JSON, 검수 catalog JSON, API용 evidence manifest JSON이다. 경로·버전·장소·이야기 ID를 명시한다. 운영 연결에는 실제 DB의 이야기 ID를 쓰며 합성 이야기로 대체하지 않는다. 내부 연결 패키지도 도감과 같은 `JEONGNEUNG-01`을 사용한다. 명시적인 내부 개발 모드와 별도 DB에서 해당 이야기 행을 검증해 연결하며, 같은 ID를 쓴다는 이유로 콘텐츠 공개·권리 승인이 부여되지 않는다. 개인 컴퓨터 경로를 코드에 고정하지 않는다. 같은 manifest를 Python과 Spring에 지정한다. 색인의 본문·전승 분류·답변 제한·주장 연결도 corpus와 대조한다.

현재 실험 색인의 `execution_scope=local_experiment_only`와 미승인 상태를 유지한다. `RAG_ALLOW_UNAPPROVED_CONTENT=true`는 내부 개발용으로만 명시하는 선택이며 콘텐츠 공개 승인이 아니다. 기본값은 false다. 사용 조건·검수·승인 상태가 준비되지 않은 현재 데이터를 운영 준비 완료로 취급하지 않는다.

## 연결과 확인 경계

[INTEGRATION.md](INTEGRATION.md)의 서버·앱 연결 계약을 따른다. 환경별 설치·설정 오류 차단·읽기 전용 검색·worker 프로토콜·15초 기한·API 수신/차감/출처 처리를 확인한다. 실제 이야기 ID·Firebase 인증·현장 설정과 실기기 화면·음성 연결을 갖춰야 해당 범위의 통합 완료로 판단한다.

출처 ID·근거 구절 연결 검증은 문장의 역사적 정확성이나 필요한 사실의 충분성을 보장하지 않는다. 답변 품질은 별도의 실제 모델 평가와 내용 검수로 판정한다.

### 공급자 통신 회귀 검사

패키지를 설치한 환경에서 저장소 루트 기준 `python -m unittest discover -s ai/tests -v`를 실행한다. 실제 키·유료 호출 없이 TLS 검증·요청 내 연결 재사용·기한·호출 상한·장애 구분·오류 본문 비노출을 검사한다. 소스를 수정했다면 패키지를 다시 설치한 뒤 설치된 배포본도 검사한다.

## 3곳 품질 기준과 정릉 명확화

[품질 기준](QUALITY.md)은 정릉·의릉·심우장에 같은 문항·출처·보류·검수 기준을 적용하는 방법과 오프라인 집계 명령을 설명한다. 평가 원문·전체 질문 풀은 실행 콘텐츠에 포함하지 않는다. ID 검증이나 합성 테스트만으로 사실 정확도·3곳 출시 품질을 통과 처리하지 않는다.

문맥 미지원 상태에서 ‘그 사람은 언제 태어났어?’처럼 대상을 특정하지 못하는 질문은 기본 planned-v4와 선택적 compact 경로 모두 명확화를 반환한다. 이 경로는 공급자·임베딩 호출이 없고, 인물 이름을 명시한 일반 질문은 기존 근거 검색으로 처리한다. 최근 문맥 지원 여부·기본 모델·기본 파이프라인·15초 제한은 그대로다.

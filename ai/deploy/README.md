# AI 런타임 운영 설치 킷

서버 담당(연주)이 운영 서버에서 AI 질문 기능을 켤 때 따르는 절차다. 민섭이 전달한 비공개 묶음(`doggabi_rag-0.3.0-py3-none-any.whl`, `approved-content-78.tar.gz`, `SHA256SUMS`)과 이 폴더의 스크립트만 사용한다. Spring 서버 자체의 실행(systemd)·HTTPS·DB·백업은 서버 담당 절차를 따르고, 이 문서는 그 서버 프로세스에 **무엇을 주입해야 AI 질문이 운영 조건으로 동작하는지**만 다룬다. 전체 계약은 [AI 런타임 인계](../../docs/handoffs/ai-runtime.md)를 따른다.

## 1. 전달물 확인

```sh
sha256sum -c SHA256SUMS          # macOS: shasum -a 256 -c SHA256SUMS
```

wheel 해시는 `release.json`의 `wheelSha256`과 같아야 한다. 묶음에는 키·평가 문항·개인 자료가 없어야 하며, 있으면 받지 않는다.

## 2. 설치

```sh
sudo -u doggabi ./install_runtime.sh --prefix /srv/doggabi/ai \
  --wheel /path/doggabi_rag-0.3.0-py3-none-any.whl \
  --content /path/approved-content-78.tar.gz
```

스크립트는 가상환경 생성 → wheel 설치 → `worker_entry.py` 복사 → 콘텐츠 추출 → `ai-sites.json` 생성 → `check_runtime.py` 사전 점검을 순서대로 수행한다. 서비스 사용자(예: `doggabi`)로 실행해 파일 소유자가 서버 프로세스와 같아야 한다.

## 3. 환경 변수와 비밀값

[ai-runtime.env.example](ai-runtime.env.example)을 서버의 EnvironmentFile로 복사해 채운다.

- `AI_RAG_PYTHON`은 **`<prefix>/venv/bin/python` 심볼릭 링크 경로 그대로** 적는다. `realpath`로 푼 경로를 쓰면 venv 밖 인터프리터가 실행되어 모든 질문이 1초 안에 `AI_PROVIDER_FAILED`로 끝난다(서버는 worker stderr를 버리므로 로그에 원인이 남지 않는다). 2026-11-15 격리 검증에서 재현했고 `check_runtime.py`가 이 경우를 잡는다.
- OpenAI 키는 `OPENAI_API_KEY_FILE`(Git 밖·서비스 사용자 소유·0600·심볼릭 링크 아님) 또는 `OPENAI_API_KEY` 중 하나만 둔다. 같은 키가 질문 생성·임베딩·인물 음성(`/api/v1/voice/speech`)에 쓰인다.
- `AI_REQUEST_HMAC_KEY`는 공급자 키와 다른 서버 비밀값이다. `DB_PATH`·`FIREBASE_CREDENTIALS`는 서버 담당 설정과 함께 주입한다.

## 4. 현장 판정 설정

[presence.example.json](presence.example.json)을 복사해 `AI_PRESENCE_CONFIG`로 지정한다. 서버는 `approved: true`가 아니면 모든 AI 질문에 `AI_PRESENCE_NOT_CONFIGURED`(503)를 돌려준다. 좌표는 지도 담당(예림)의 검수 결과로 확정한다. 예시의 정릉·의릉 좌표는 궁능유적본부 공식 안내 지도점이고 심우장은 임시 좌표다. 앱의 현장 판정과 **같은 지점·반경**을 써야 앱은 통과하는데 서버가 거절하는 어긋남이 생기지 않는다.

## 5. 이야기 행

운영 DB의 Flyway 시드는 `sites`만 넣고 `stories`는 넣지 않는다(로컬 프로필의 `CollectionLocalSeed`만 넣는다). 질문 API는 `stories(story_id, site_id)` 행이 없으면 `AI_CONTEXT_MISMATCH`(400)를 돌려주고 도감·북마크도 같은 관계를 쓴다. 첫 출시 이야기 3행(`JEONGNEUNG-01`·`UIREUNG-01`·`SIMWOOJANG-01`, seq 1)은 서버를 멈추고 DB를 백업한 뒤 다음으로 1회 등록한다.

```sh
./seed_stories.py --db /srv/doggabi/data/doggabimasil.db          # 점검
./seed_stories.py --db /srv/doggabi/data/doggabimasil.db --apply  # 등록
```

Flyway 마이그레이션으로 넣는 방안은 기존 서버 테스트가 `JEONGNEUNG` seq 1 행을 직접 만들기 때문에 `UNIQUE(site_id, seq)`와 충돌한다. 정식 마이그레이션은 서버 담당이 테스트 조정과 함께 결정한다. 합성·데모 값을 넣지 않는다.

## 6. 서버 시작 전 점검

```sh
./check_runtime.py --env-file /etc/doggabi/ai-runtime.env --approval /srv/doggabi/ai/content/approval.json
```

`RESULT PASS`가 나와야 한다. 점검 내용: 인터프리터에서 `doggabi_rag 0.3.0` import, worker 경로, 3곳 콘텐츠의 `content-info.json`·`approval.json` 해시 일치와 운영 승인값, 설치본이 override 없이 콘텐츠를 읽는지, 키 파일 권한, 파이프라인·공급자·대체 설정, presence 설정의 `approved`와 3곳 지점. 네트워크·공급자 호출은 하지 않는다.

## 7. 서버 시작 후 확인

1. `GET /api/v1/ai/questions/<임의 UUID>`에 토큰 없이 요청하면 401이어야 한다(서버 기동·AI 모듈 로드 확인).
2. 실제 Firebase 회원 토큰으로 3곳에 각 1문항씩 질문해 `DELIVERY_PENDING → receipt → COMPLETED`와 출처 표시를 확인한다. `backend/scripts/ai_api_client.py`를 쓸 수 있다.
3. 범위 밖 질문 1문항이 `INSUFFICIENT_EVIDENCE`로 보류되는지, 허용 지점 밖 좌표가 `AI_NOT_ON_SITE`(403)인지 확인한다.
4. 첫 질문은 Python 기동·임베딩 대기 때문에 느릴 수 있다. 격리 검증(2026-11-15)에서 서버 HTTP 기준 글자 준비 2.5~8.3초, 첫 질문 1건은 15초 초과였다. 반복 시간 초과는 공급자 상태·네트워크를 먼저 본다.

## 8. 운영 한도와 중지

서버는 UID별 질문 20회·요약 5회/일, 생성 3회/분·동시 1회, 서버 전체 6회/분·200회/일(`AI_PROVIDER_QUESTIONS_*`)을 넘는 요청을 모델 호출 전에 차단한다. 월 비용 초안은 인계 문서를 따르며, 공급자 콘솔의 사용량 알림·잔액을 운영 담당자가 별도로 확인한다. AI만 멈춰야 하면 `AI_RAG_MODE=disabled`로 재시작하면 질문 API가 `AI_CONTENT_NOT_READY`(503)를 돌려주고 나머지 서버 기능은 유지된다.

## 9. 롤백

이전 wheel을 같은 venv에 `pip install --force-reinstall --no-deps`로 되돌리고 `AI_RAG_SITES`를 이전 콘텐츠 디렉터리로 바꾼 뒤 재시작한다. 콘텐츠 버전이 바뀌면 진행 중 세션의 요약은 `AI_CONTEXT_UNAVAILABLE`로 무효화된다. 이는 설계된 동작이다.

# 질문의 실제 기기 위치 연결 수정

2026-11-16. 코드 수정·빌드·에뮬레이터 위치 수집 확인 완료. 서버 재시작은 수행하지 않았다. PR용 브랜치: `fix/front/device-location-presence-yelim` → `front-develop`.

## 변경

- 질문은 기본적으로 GPS/network provider의 새 위치를 최대 12초 수집한다. 정밀 권한·좌표·정확도 50m·측정 후 20초 이내를 확인하고 **실제 측정 시각**을 UTC로 전송한다. 서버는 최종 허용 구역과 시각을 재검사한다.
- `app-development.json`에 고정 좌표가 남아 있어도 기본 `presenceMode`는 `device`다. 합성 위치는 디버그 설정에 `"presenceMode":"synthetic"`을 명시한 경우만 사용한다.
- 질문 취소/종료를 수집 중 확인하고 구독을 해제한다. 실패·권한 없음에는 질문 POST를 보내지 않는다.
- 범위 밖(AI_NOT_ON_SITE), 위치 확인 불가(AI_PRESENCE_UNVERIFIED), 서버 위치 정책 미설정(AI_PRESENCE_NOT_CONFIGURED)을 구별해 안내한다.
- 서버의 ai-demo에서도 명시한 AI_PRESENCE_CONFIG가 있으면 그 파일을 읽는다. 미승인 파일은 차단하며 합성 정책으로 우회하지 않는다. 파일을 지정하지 않은 기존 ai-demo는 합성 정책 유지.
- handoff 실행 도구는 AI_PRESENCE_CONFIG를 서버 프로세스에 전달하고, 이 설정이 있으면 앱 개발 설정도 presenceMode=device로 생성한다. 설정이 없으면 synthetic을 명시한다. 기존 presence 필드는 호환성을 위해 남지만 device 모드에서는 사용하지 않는다.

## 팀원 적용 순서

1. 수정된 프론트와 백엔드 코드를 모두 적용하고 앱을 다시 빌드/설치한다. PR 병합 전에는 수정 브랜치를 사용하고, 병합 후에는 front-develop을 갱신한다.
2. 서버를 실행하는 터미널에서 다음과 같이 지정한다. 아래 경로는 저장소 최상위에서 실행했을 때의 경로다.

```sh
export AI_PRESENCE_CONFIG="$PWD/docs/handoffs/fixtures/presence.json"
```

3. 기존 서버를 종료하고 최신 코드로 재빌드·재시작한다. 환경변수는 이미 실행 중인 JVM에 반영되지 않는다. handoff를 쓰면 기존 실행 명령 `python3 backend/scripts/start_ai_handoff.py`를 Python 3.11+ 환경에서 다시 실행하고 `python3 backend/scripts/connect_android.py`로 생성된 설정을 앱에 전달한다. 기존 JDK·공급자 키 환경 설정은 그대로 필요하다.
4. 앱에 정밀 위치 권한을 허용하고 에뮬레이터 GPS를 위도 37.60218 / 경도 127.00566으로 설정한다. 질문한다. 실측 시각/정확도가 미달이면 현장 밖이라는 문구 대신 위치 확인 불가 안내가 나와야 한다.

일반 서버/Firebase 로그인 사용자는 개발용 설정이 필요 없다. 공통 API_BASE_URL과 서버 AI_PRESENCE_CONFIG를 설정한다. ai-demo의 실제 Firebase 인증 제한은 그대로이며 이 변경으로 로그인 문제가 해결되지는 않는다.

## 검증

- Android 단위 테스트 197개 통과, assembleDebug 성공.
- 서버 AiGuardTests 6개 통과: 실제 정릉 좌표 허용, 합성 좌표 거부, 미승인 파일 차단 포함.
- handoff/connect_android Python 테스트 41개 통과.
- 임시 Android instrumentation 시험 통과: 예전 합성 좌표가 담긴 앱 개발 파일을 유지한 상태에서 정릉 에뮬레이터 GPS가 PresenceGate.currentPresence에 반환됨. 취소 시 null 및 측정 시각 신선도 확인. [결과](evidence/device-location-fix/emulator-test.txt), [시험 소스](evidence/device-location-fix/PresenceSmokeRunner.java). 임시 시험 APK는 제거했다.
- 에뮬레이터는 정릉 좌표로 두고 앱을 재실행했다. 위치 권한은 허용 상태다.

## 남은 범위

실제 공급자 답변 생성·일반 서버 API·팀원 기기의 종단 간 검증은 아직 하지 않았다. 현재 로컬 서버 프로세스는 재시작하지 않아 이전 정책을 계속 사용한다.

해설/답변 음성 재생의 동기 PresenceGate.check()는 서버의 실제 현장 판정과 아직 연결되지 않았다. 실제 위치를 수집했다는 사실만으로 ON_SITE를 반환하지 않는다. 이번 수정은 질문 전송의 실제 GPS 연결과 위치 오류 구분이며, 재생 게이트 완료를 뜻하지 않는다.

## front-develop 기준 재검증

기준 커밋 `64b8169`. main의 다른 219개 커밋을 포함하지 않고 이번 변경만 옮겼다. 서버 충돌은 기존 RAG 설정을 유지하며 위치 정책 부분만 해결했다. 이 브랜치에서 Android 197개, 서버 AiGuardTests 6개, Python 실행/연결 도구 38개 테스트가 통과했고 Android 빌드 및 3곳 반경 설정 검증도 통과했다. 앞의 41개 Python 결과와 에뮬레이터 기록은 main 기반 초기 구현 시점의 기록이다.

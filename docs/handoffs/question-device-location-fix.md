# 질문의 실제 기기 위치 연결 수정

> **2026-11-18 이후 변경(#172·#173):** 서버는 위치를 받지 않는다. 현장 판정은 앱이 이 `presence.json`으로 기기 안에서만 하며, `AI_PRESENCE_CONFIG`는 더 이상 쓰지 않는다. 아래 서버 설정 내용은 변경 전 기록이다.

2026-11-16. 코드 수정·빌드·에뮬레이터 위치 수집 확인 완료. 이후 로컬 서버를 승인된 presence.json으로 재시작하고 앱 설정을 device 모드로 다시 연결했다. PR용 브랜치: `fix/front/device-location-presence-yelim` → `front-develop`.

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

실제 공급자 답변 생성·일반 서버 API·팀원 기기의 종단 간 검증은 아직 하지 않았다. 실제 기기 GPS 정확도 검증은 별도로 필요하다.

해설 재생의 실제 위치 판정도 아래 후속 수정으로 연결했다. 질문에 대한 서버 판정과 앱의 오프라인 재생 판정은 같은 공개 정책 파일을 사용하지만 별도로 실행된다. 서버의 정책만 바꾸면 설치된 앱에 자동 반영되지 않으므로 정책 변경 시 앱도 다시 빌드해야 한다.

## front-develop 기준 재검증

기준 커밋 `64b8169`. main의 다른 219개 커밋을 포함하지 않고 이번 변경만 옮겼다. 서버 충돌은 기존 RAG 설정을 유지하며 위치 정책 부분만 해결했다. 이 브랜치에서 Android 197개, 서버 AiGuardTests 6개, Python 실행/연결 도구 38개 테스트가 통과했고 Android 빌드 및 3곳 반경 설정 검증도 통과했다. 앞의 41개 Python 결과와 에뮬레이터 기록은 main 기반 초기 구현 시점의 기록이다.

## 후속 수정: 거리 0m에서도 해설이 차단되던 문제

- 원인: device 모드의 재생용 check()가 항상 UNVERIFIED를 반환했다. 지도 거리 계산과 질문 GPS 수집은 별도 경로였으므로 거리가 표시돼도 해설은 차단됐다.
- 명시적인 해설 시작·재개와 답변 음성 재생에서 정밀 권한 확인 후 GPS를 수집한다. 승인된 공개 presence.json을 빌드 시 assets로 복사하고 해당 장소의 원형 허용 구역과 정확도·시각을 검사한다. 범위 밖과 확인 불가를 구분한다.
- 장소별 주제 시작은 이전 장소가 아닌 선택한 주제의 siteId로 검사한다. 화면 이탈·다른 장소 선택·취소 시 대기 중인 위치 요청 결과를 무효화한다.
- Android 단위 테스트 **201개 통과**, debug 및 임시 instrumentation APK 빌드 성공. 승인된 세 장소, 다른 장소, 오래된/미래/부정확한 위치, 미승인/잘못된 정책, 여러 원의 합집합을 검증했다.
- emulator-5554의 실제 Android LocationManager 입력을 정릉 37.60218 / 127.00566으로 설정: 정릉 ON_SITE, 의릉 OFF_SITE, 취소 시 null을 확인했다. [instrumentation 결과](evidence/device-location-fix/playback-emulator-test.txt).
- 앱에서 기본 해설 카드 선택 후 정릉 해설 화면 전환 및 재생 시간 진행·일시정지 버튼 표시를 확인했다. [화면 증거](evidence/device-location-fix/playback-success.png). 이 결과는 에뮬레이터의 모의 GPS를 통한 검증이며 실기기 현장 검증은 아니다.

# 질문 위치 판정 점검 — 2026-11-16

> 후속 코드 수정: [실제 기기 위치 연결](question-device-location-fix.md). 아래는 수정 전 조사/승인 시점의 기록이다.

현재 로컬 코드·설치 앱·서버 설정을 점검했다. 팀원 기기/서버의 실제 설정과 응답은 아직 전달받지 않았으므로 팀원 장애의 단일 원인을 확정한 기록은 아니다.

## 확인한 사실

- 앱 `site/PresenceGate.currentPresence()`는 실제 GPS 대신 `AiDevConfig.presenceForSite()` 좌표를 전송한다. 개발 설정이 없거나 정밀 위치 권한이 없으면 null이다. 에뮬레이터 GPS만 변경해도 질문 위치는 변경되지 않는다.
- 이 컴퓨터 설치 앱의 개발 설정은 JEONGNEUNG, latitude 37.0 / longitude 127.0이었다. 인증 토큰은 출력/기록하지 않았다.
- 이 컴퓨터의 handoff 서버는 local,ai-demo로 실행 중이었다. `AiConfiguration.aiPresencePolicy()`는 이 모드에서 설정 파일보다 먼저 합성 정책(37,127 반경150m)을 반환한다.
- 일반 서버는 `AI_PRESENCE_CONFIG`에 지정한 파일을 읽는다. 실제 정릉용 정책과 개발 좌표는 호환되지 않는다.
- `QuestionJson.fromFailure()`는 AI_NOT_ON_SITE(범위 밖)와 AI_PRESENCE_UNVERIFIED(위치 없음·정확도·시각 문제)를 모두 NOT_ON_SITE 화면 상태로 바꾼다. 화면 문구만으로 위치가 실제로 정릉 밖이라고 단정할 수 없다.

## 서버 코드 재현 결과

실제 `AiPresencePolicy`와 `AiConfiguration`을 사용하는 임시 JUnit 테스트 2개, 실패 0. [테스트 소스](evidence/presence-diagnosis/PresenceConfigurationDiagnosisTest.java), [JUnit 결과](evidence/presence-diagnosis/test-results.xml).

| 서버 정책 | 질문 위치 | 결과 |
|---|---|---|
| 승인된 presence.json | 정릉 대표점 37.602178717850805,127.0056565434175 | 통과 |
| 승인된 presence.json | 개발 좌표 37,127 | AI_NOT_ON_SITE |
| 승인된 presence.json | 위치 없음 | AI_PRESENCE_UNVERIFIED |
| ai-demo + 승인 파일 경로도 지정 | 개발 좌표 37,127 | 통과 |
| ai-demo + 승인 파일 경로도 지정 | 실제 정릉 대표점 | AI_NOT_ON_SITE |

이는 정책 계층 재현이며 실제 질문 생성/API/기기 GPS 통합 시험은 아니다. 앱·서버 구현 및 실행 설정은 수정하지 않았다.

## 해결 방향

실제 위치 시험: 일반 서버 또는 ai-integration에서 승인된 presence.json을 읽게 하고, 앱이 실제 측정한 latitude/longitude/accuracyMeters/measuredAt을 질문에 전달하도록 연결해야 한다. 측정 시각을 전송 시각으로 덮지 않고, 오래된 위치·정확도 미달·설정 누락·현장 밖을 구별한다. 해설/질문 사전 gate도 같은 실제 위치 흐름으로 맞춰야 한다.

개발용 질문 시험만 할 때: 앱과 ai-demo가 같은 합성 좌표를 쓰는 현행 방식은 동작하지만 실제 정릉 위치 검증 완료로 기록하지 않는다. 새 presence.json을 ai-demo에 지정하는 것만으로는 바뀌지 않는다.

팀원에게 확인할 항목: 실제 오류 코드, 앱 브랜치/빌드, 서버 활성 프로필, 에뮬레이터 GPS와 앱 개발 설정 중 어느 좌표를 바꿨는지. 인증 토큰·회원정보는 공유할 필요가 없다.

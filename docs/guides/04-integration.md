# 통합 코드 실행·검증

앱·회원/음성 서버·AI·공용 문서를 main에서 함께 받는다. 변경은 각 파트 작업 PR에서 검토한 뒤 통합한다. 이 문서는 실행 계약이며 실제 인증·현장·답변 품질 전체의 완료 선언이 아니다.

## 앱

1. Android Studio에서 `frontend`를 연다. JDK는 Android Studio 내장 JBR, SDK는 프로젝트의 compileSdk에 맞춰 설치한다.
2. 팀이 공유한 Firebase 앱 설정은 `frontend/app/google-services.json`, 지도 키는 `frontend/local.properties`의 `NAVER_MAP_KEY_ID`로 설정한다. 두 파일은 Git에 넣지 않는다.
3. 디버그도 공통 API 주소를 `-PdoggabiApiBaseUrl=http://127.0.0.1:8080/` 등으로 명시한다. 환경 변수 또는 `local.properties`도 지원한다. `SITE_API_BASE_URL`, `VOICE_API_BASE_URL`은 생략하면 공통 주소를 사용하며 별도로 지정할 수도 있다. 주소가 없으면 구성 오류를 표시한다.
4. 에뮬레이터는 오디오를 켜고 실행한다. 서버 포트에 `adb reverse tcp:8080 tcp:8080`을 설정한다. 다른 포트를 쓰면 양쪽 포트를 그에 맞춘다.
5. 앱 테스트·빌드: `./gradlew :app:testDebugUnitTest :app:assembleDebug :app:lintDebug`. Windows에서는 `gradlew.bat`를 사용한다.

회원·지도·음성 주소는 용도가 다르므로 각각 확인한다. 릴리스 서버 주소는 HTTPS로 지정하며 디버그의 loopback 설정을 배포 주소로 사용하지 않는다.

## 회원·음성 서버

- JDK 17에서 `backend`의 `./gradlew bootRun`을 실행한다. Windows는 `gradlew.bat bootRun`.
- `FIREBASE_CREDENTIALS`에 팀 Firebase 서비스 계정 파일 경로를 지정한다. 실제 토큰을 검증하며 키는 Git·앱에 배포하지 않는다.
- 음성은 기본 OpenAI이며 `OPENAI_API_KEY` 또는 저장소 밖 `OPENAI_API_KEY_FILE` 중 하나를 설정한다. 정릉 기본 목소리는 coral이다. 키가 없으면 음성 API만 미설정 오류를 반환한다.
- 공개 장소 조회 `GET /api/v1/sites`는 인증 없이 세 장소와 기본 이야기 ID를 반환한다. 지도 좌표의 `PROVISIONAL`은 실제 현장 인증 좌표의 승인 완료를 뜻하지 않는다. 계약은 [서버 API](../../backend/API.md)를 따른다.
- API 계약: [회원](../../backend/AUTH_API.md), [음성](../../backend/VOICE_API.md).
- 검증: `./gradlew test bootJar`. 테스트 DB는 `build/test-db/`에서 분리한다.

## AI 개발 연결

[개발 서버 실행](../../backend/HANDOFF-QUICKSTART.md), [Android 연결](../../ai/INTEGRATION.md)을 따른다. 이 모드는 loopback·전용 개발 토큰·합성 위치만 사용한다.

- `ai-demo`는 실제 Firebase 키를 요구하지 않는다. 개발 토큰으로 회원·음성 API를 호출하면 인증 오류를 반환한다.
- Firebase 회원/익명 UID 인증 어댑터는 구현돼 있다. 환경별 인증과 실제 현장 연결은 별도 실행 검증이 필요하다. 현재 AI 개발 토큰은 합성 인증이다.
- 실제 회원·인물 답변 음성의 왕복 검증에는 위 회원·음성 서버가 필요하다. 개발 AI와 따로 실행하면 서로 다른 포트를 사용한다.
- 공급자 응답 지연·할당량은 빌드 성공과 별도로 확인한다. 15초 제한을 넘긴 결과는 폐기하고 수신 확인 없이 차감하지 않는다.

## DB 이력 통합

| 버전 | 통합 기준 |
|---|---|
| V1·V2 | 기존 스키마·유적지 시드 유지 |
| V3 | back-develop의 `V3__member_optional_consents.sql` 유지 |
| V4 | `V4__ai_question_requests.sql`: AI 요청·한도·사용량 |
| V5 | Firebase 검증 주체·익명 UID |
| V6 | 요약·신고 |
| V7 | 도감 저장 |
| V8 | 계정 탈퇴 |
| V9 | 신고 검토 |
| V10 | 공개 장소 좌표 상태 (`coordinate_status`) |

기존 회원 DB(V3) → V4에서 회원·동의 값 보존을 자동 테스트한다. 배포/공유 DB를 변경하기 전에는 백업한다.

**구 AI 전용 DB에 `V3__ai_question_requests.sql` 적용 이력이 있으면 통합 런처가 거부한다.** 기존 AI 런처를 종료하고 `backend/data/handoff` 전체를 별도 보관한 다음, 빈 handoff 디렉터리로 개발 서버를 시작한다. 기존 DB·Flyway 이력을 삭제하거나 `repair`로 덮어쓰지 않는다. 이 절차는 합성 개발 DB의 재준비이며 실제 회원 DB를 초기화하는 지시가 아니다.

## 남은 공동 검증

- 실제 Firebase 로그인 → 회원 조회·가입 → 지도 복귀
- 실제 인증을 사용한 인물 답변 음성 재생·실패 대체·전면/백그라운드 전환
- 실제 위치와 AI 권한 연결, 동일 세션 후속 질문
- 현재 공급자에서 15초 안에 완료되는 실제 질문, 말투 변경 후 답변 품질 재평가

검증하지 않은 항목을 PR 병합이나 자동 검사 성공만으로 완료 처리하지 않는다.

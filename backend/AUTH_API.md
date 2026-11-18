# 회원 등록·인증 API

PR #26 · Java 17 / Spring Boot · 회원 기능의 백엔드 계약. 앱이 Firebase에서 발급받은 ID 토큰으로 호출한다. `google-services.json`은 Android 앱 설정이고, 서버 서비스 계정 JSON과 다르다. 둘 다 Git에 넣지 않는다.

## 실행과 인증

- 로컬은 `./gradlew bootRun`, 배포는 영구 DB의 절대 경로 `DB_PATH`와 서버 서비스 계정 파일 경로 `FIREBASE_CREDENTIALS`를 지정한다. 기본 로컬 키 위치는 `backend/secrets/doggabimasil-firebase-key.json`이다.
- Firebase ID 토큰의 서명·만료·발급 프로젝트·폐기·계정 정지를 확인한다. Firebase 검증 장애는 로그인 실패와 구분해 재시도 가능한 503으로 반환한다. [공식 세션 검증 안내](https://firebase.google.com/docs/auth/admin/manage-sessions)를 따른다.
- UID·로그인 제공사는 요청 본문이 아니라 검증된 토큰에서 얻는다. 회원용 API는 Google·이메일 제공사, 등록·회원 상태·이메일 인증을 확인한다. 이전 익명 토큰은 같은 UID가 회원으로 전환돼도 개인 회원 API 권한으로 사용하지 못한다.
- 비회원 AI 질문·신고는 별도 익명 주체·한도 계약을 따른다. `optionalToken()`의 null이나 회원 미등록 상태를 질문 허가로 쓰지 않는다. 익명 AI·신고는 별도 어댑터에서 연결한다.

## 요청·응답

공통 헤더는 `Authorization: Bearer <Firebase ID token>`이다. POST는 `Content-Type: application/json`이다.

| API | 역할 | 성공 |
|---|---|---|
| POST /api/v1/members | 필수 동의·닉네임·약관 버전 확인 후 최초 회원 등록 | 201 최초 생성 / 200 같은 UID 기존 회원 |
| GET /api/v1/members/me | 본인 회원 정보와 이번 토큰의 이메일 인증 상태 | 200; 미등록은 403 |
| GET /api/v1/members/me/profile | 본인 닉네임과 프로필 사진 조회 | 200 |
| PUT /api/v1/members/me/profile | 본인 닉네임과 프로필 사진 저장 | 200 |
| PUT /api/v1/members/me/consents/location | 위치기반서비스 이용약관 선택 동의 변경(동의·철회) | 200 `{"location": true}` |

프로필 저장 본문은 `nickname`과 `imageBase64`를 포함한다. 사진은 최대 512×512 픽셀, 256 KiB의 JPEG이며, `imageBase64: null`은 사진을 삭제한다. 두 API 모두 활성 회원 인증이 필요하다.

`GET /api/v1/members/me`의 `meetingDays`는 한국 시간으로 가입일이 1인 일수다.

위치 동의 변경 본문은 `{"agreed": true}` 또는 `{"agreed": false}`다. 값이 없으면 400 `REQUEST_INVALID`, 탈퇴 대기면 403 `AUTH_ACCOUNT_DELETING`이다.

AI 질문(`POST /api/v1/ai/questions`)은 위치를 서버로 보내므로 위치기반서비스 이용약관 동의가 있어야 받는다(위치정보법 제18조, `doggabi.ai.location-consent-required`, 기본 true·ai-demo만 false). 회원 DB 동의가 없고 요청에 `"locationConsent": true`도 없으면 위치를 판정하기 전에 403 `AI_LOCATION_CONSENT_REQUIRED`로 거절한다. 앱은 동의 화면을 거친 뒤에만 `locationConsent: true`를 보내고, 회원이면 서버가 그 동의를 `consent_location=1`로 남긴다. 둘러보기(익명) 이용자는 요청의 값으로만 판단한다.

POST 예시:

```json
{
  "nickname": "마실친구",
  "termsVersion": "draft-2026-11",
  "ageConfirmed": true,
  "serviceTermsAgreed": true,
  "privacyAgreed": true,
  "locationAgreed": false,
  "notificationAgreed": false
}
```

닉네임은 코드 포인트 기준 1~12자다. Google은 nickname을 생략하면 계정 이름을 최대 12자 사용하고 이름이 없으면 ‘마실친구’다. 이메일 가입자는 이메일 인증 전에도 가입 동의 등록과 `/members/me` 조회가 가능하지만 개인 기능은 메일 인증 후에만 이용한다. 같은 UID 재등록은 기존 닉네임·동의를 변경하지 않는다.

성공 결과 필드는 `uid`, `nickname`, `provider`, `emailVerified`, `status`, `termsVersion`, `agreedAt`, `consents`다. consents는 `location`, `notification` 두 boolean이다. 앱 `Consents.TERMS_VERSION`과 서버 `doggabi.terms.version`을 함께 관리한다. 현재 값은 개발용 약관 버전이며 약관 본문 확정·게시 완료를 뜻하지 않는다.

## 오류

회원 API는 `{code, message, retryable, retryAt}` 형식이며 retryAt은 현재 null이다.

| HTTP | code | 앱 처리 |
|---|---|---|
| 401 | AUTH_REQUIRED | 유효한 Firebase 토큰 준비·재로그인 |
| 403 | AUTH_REGISTRATION_REQUIRED | 필수 가입 동의로 이동 |
| 403 | AUTH_EMAIL_NOT_VERIFIED | 이메일 인증 확인·토큰 갱신 |
| 403 | AUTH_ACCOUNT_DELETING | 개인 기능 차단 |
| 403 | AUTH_PROVIDER_UNSUPPORTED | 회원 API는 Google·이메일만 허용 |
| 400 | MEMBER_CONSENT_REQUIRED / MEMBER_NICKNAME_INVALID | 입력·필수 동의 확인 |
| 409 | MEMBER_TERMS_OUTDATED | 현재 약관 버전 확인 |
| 503 | AUTH_VERIFICATION_UNAVAILABLE | 인증 서버 장애 안내, retryable=true; 회원 생성 없음 |

기존 AI API v0.1.0은 `{requestId, error:{code,message,retryable,retryAt}}` 형태다. **오류 필드의 의미와 외부 JSON 포장은 구분**하고 회원 API 응답을 AI 응답 파서에 그대로 넘기지 않는다. AI와 합칠 때는 AI 전용 advice가 전역 예외 처리에 가려지지 않는지도 검사해야 한다.

## 현재 통합과 검증 범위

- 앱 `MemberApi.register()`·`MemberApi.me()`와 회원 응답 파서가 등록·조회에 연결돼 있다. 로컬 닉네임·동의값만으로 회원 권한을 부여하지 않는다.
- 통합 DB는 V1~V9 마이그레이션을 사용한다. 회원 동의 V3·AI 요청 V4와 이후 신고·탈퇴·도감·요약 관계를 보존한다. 기존 DB·Flyway 이력을 자동 삭제/repair하지 않는다.
- 일반 Firebase 인증과 guarded `ai-demo` 개발 인증은 [통합 실행 안내](../docs/guides/04-integration.md)를 따라 구분한다. 비회원 AI 질문·신고는 익명 주체 어댑터와 별도 한도를 사용한다.
- SDK/토큰 대역과 격리 SQLite 검증, 실제 Firebase 계정·앱 검증, 운영 배포 검증은 각각 구분해 기록한다.

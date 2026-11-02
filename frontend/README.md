# 도깨비마실 Android 앱

Android Java/XML · minSdk 29 · targetSdk 36 · 패키지 `kr.doggabi.masil`

## 처음 실행할 때

1. Android Studio에서 `frontend/` 폴더를 연다.
2. Firebase 콘솔 → 프로젝트 설정 → 일반 → 내 앱 → Android 앱(`kr.doggabi.masil`)에서 `google-services.json`을 내려받아 `frontend/app/`에 둔다.
   - 이 파일은 커밋하지 않는다(`.gitignore`에 포함).
   - 파일이 없어도 빌드는 되지만 로그인은 동작하지 않는다.
3. Google 로그인을 쓰려면 실행하는 PC의 디버그 서명 SHA-1·SHA-256이 같은 Firebase Android 앱에 등록되어 있어야 한다.
   - 확인: `./gradlew :app:signingReport`
   - Play로 배포한 빌드는 Play Console의 앱 서명 키 SHA도 등록해야 한다.
4. Firebase 콘솔 → Authentication → 로그인 방법에서 Google과 이메일/비밀번호가 켜져 있어야 한다.

## 로그인 화면 구성

Figma "민섭 파트 — 스플래시 & 로그인" 기준.

| 화면 | 클래스 | Figma |
|---|---|---|
| 01 스플래시 · 02 시작하기 · 03 Google 대기 · 04 취소 토스트 · 05 첫 가입 동의 | `auth.StartActivity` | 25:280 · 25:308 · 25:362 · 25:408 · 25:447 |
| 06~09 이메일 로그인 | `auth.EmailLoginActivity` | 26:436 · 26:485 · 26:535 · 26:587 |
| 10 가입 · 정보 입력 | `auth.SignUpActivity` | 26:647 |
| 11 가입 · 약관 동의 | `auth.SignUpConsentActivity` | 26:708 |
| 12 메일 인증 대기 | `auth.EmailVerifyActivity` | 26:796 |
| 임시 홈 (지도 연결 전) | `HomeActivity` | - |

아직 연결하지 않은 것:

- 서버 회원 등록 API(토큰 검증 + users 저장). 동의·닉네임은 `MemberStore`에 임시 보관한다.
- 비밀번호 찾기(13), 약관 본문, 지도 화면.

## 글꼴

- 제목: 고운바탕 Bold, 워드마크: 나눔손글씨 붓. 둘 다 SIL OFL 1.1이며 라이선스는 `licenses/`에 있다.
  - 고운바탕은 KS X 1001 한글 2,350자 + 영문·기호, 나눔손글씨 붓은 "도깨비마실" 5자만 남겨 크기를 줄였다.
  - 제목에 이 범위 밖 글자를 쓰면 기본 글꼴로 보인다.
- 본문: Noto Sans KR → Android 기본 한글 글꼴(Noto Sans CJK)을 쓴다.

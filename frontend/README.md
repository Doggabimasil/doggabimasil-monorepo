# 도깨비마실 Android 앱

Android Java/XML · minSdk 29 · targetSdk 36 · 패키지 `kr.doggabi.masil`

## 지도 작업 브랜치에서 실행하기

- 작업 브랜치: `feature/front/map-yelim`.
- 기준 앱: 로컬 원격 추적 브랜치 `origin/feat/front/login-yeon`의 `669093de6b846771999458e6220d13aab348aeac`에서 `frontend/`만 가져왔다. 서버·다른 팀원의 화면은 병합하지 않았다.
- 기존 패키지 `kr.doggabi.masil`, Java/XML, 시작 화면과 로그인/둘러보기 흐름을 유지한다. 팀 전체 통합 기준 확정과는 별개인 지도 개발용 기준이다.
- 첫 작업 범위는 기존 앱의 빌드와 실행 준비다. 지도 SDK·마커·장소 API는 아직 연결하지 않았다.

1. Android Studio의 **File → Open**에서 이 저장소의 `frontend/` 폴더를 연다. 저장소 루트나 `app/` 폴더가 아니다.
2. Gradle 동기화를 완료한다. 이 프로젝트는 Android SDK Platform 36을 사용한다.
3. 실행 구성 `app`과 에뮬레이터(API 29 이상)를 선택하고 **Run ▶**을 누른다.
4. 시작 화면의 **로그인 없이 둘러보기**를 누른다.
5. 임시 홈에 **로그인 없이 둘러보는 중이에요.**, **지도 화면은 다음 작업에서 연결돼요.**가 나오면 첫 진입 확인이다.
6. **로그인하러 가기**로 시작 화면에 돌아오는지, 다시 둘러보기로 진입하는지 확인한다.

이 확인에는 `google-services.json`, Google 로그인, 네이버 지도 키가 필요하지 않다. Firebase 설정 파일 없이 로그인 기능을 검증한 것으로 기록하지 않는다. `local.properties`와 Firebase 설정 파일은 Git에서 제외한다. 기존 디버그 서명 키를 삭제하거나 재생성할 필요는 없다.

터미널에서 APK를 빌드하려면 `frontend/`에서 `./gradlew :app:assembleDebug`를 실행한다. Mac에서 Java 경로를 찾지 못하면 다음처럼 Android Studio 내장 JDK를 지정할 수 있다.

```sh
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :app:assembleDebug
```

APK 경로: `app/build/outputs/apk/debug/app-debug.apk`.

검증 기록(2026-11-04): 이 Mac에서 Android Studio 내장 JDK 25.0.3, Gradle 9.6.0, AGP 9.5.0으로 `:app:assembleDebug --no-daemon` 성공(37개 작업 실행), APK 생성 확인. SDK Platform 36이 없어 설치한 뒤 빌드했다. `gradlew` 실행 권한을 부여했다. Firebase 설정 없는 빌드이며, 에뮬레이터 화면·실제 로그인·지도 표시는 아직 미검증이다. 기존 Gradle 옵션의 사용 중단 경고가 남아 있으므로 빌드 도구 업그레이드는 별도 작업으로 다룬다.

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

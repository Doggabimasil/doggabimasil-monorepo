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
5. 로그인·가입은 서버 회원 API(`/api/v1/members`)를 부른다.
   - 디버그 빌드 기본 주소: `http://127.0.0.1:8080` → PC에서 `cd backend && ./gradlew bootRun` 후 `adb reverse tcp:8080 tcp:8080`
   - 다른 주소: `./gradlew assembleDebug -PdoggabiApiBaseUrl=https://...` 또는 `gradle.properties`에 `doggabiApiBaseUrl=`
   - 릴리스 빌드는 주소를 지정해야 한다. 지정하지 않으면 로그인 시 "서버 주소가 설정되지 않아…" 안내가 나온다.

## 로그인 화면 구성

Figma "민섭 파트 — 스플래시 & 로그인" 기준.

| 화면 | 클래스 | Figma |
|---|---|---|
| 01 스플래시 · 02 시작하기 · 03 Google 대기 · 04 취소 토스트 · 05 첫 가입 동의 | `auth.StartActivity` | 25:280 · 25:308 · 25:362 · 25:408 · 25:447 |
| 06~09 이메일 로그인 | `auth.EmailLoginActivity` | 26:436 · 26:485 · 26:535 · 26:587 |
| 10 가입 · 정보 입력 | `auth.SignUpActivity` | 26:647 |
| 11 가입 · 약관 동의 | `auth.SignUpConsentActivity` | 26:708 |
| 12 메일 인증 대기 | `auth.EmailVerifyActivity` | 26:796 |
| 지도 홈 | `HomeActivity` | - |

서버 회원 확인 흐름 (`auth.MemberApi`):

- 앱 시작(세션 있음)·Google 로그인·이메일 로그인 뒤 `GET /api/v1/members/me`로 회원 여부를 확인한다.
  - 회원 → 지도 홈(이메일 미인증이면 12 메일 인증 대기), 미등록 → 동의 시트, 삭제 대기 등 → 로그아웃 후 안내
  - 앱 시작 때 서버에 닿지 못하면 그대로 들어가고, 개인 기능 요청 때 서버가 다시 판정한다.
- 동의는 `POST /api/v1/members`로 서버에 저장한다(05 시트·11 화면). 이메일 가입은 계정 생성 뒤 서버 등록이 실패하면 같은 화면에서 등록만 다시 시도한다.

아직 연결하지 않은 것: 비밀번호 찾기(13), 약관 본문, 실제 장소 서버·현장 위치 판정.

## 글꼴

- 제목: 고운바탕 Bold, 워드마크: 나눔손글씨 붓. 둘 다 SIL OFL 1.1이며 라이선스는 `licenses/`에 있다.
  - 고운바탕은 KS X 1001 한글 2,350자 + 영문·기호, 나눔손글씨 붓은 "도깨비마실" 5자만 남겨 크기를 줄였다.
  - 제목에 이 범위 밖 글자를 쓰면 기본 글꼴로 보인다.
- 본문: Noto Sans KR → Android 기본 한글 글꼴(Noto Sans CJK)을 쓴다.

## 로그인·해설·질문 통합

앱 기반은 연주의 `feat/front/login-yeon`, 해설·질문 기능은 `front-develop`의 PR #19를 사용한다.
빌드는 Groovy Gradle과 `kr.doggabi.masil` 패키지 하나로 통일한다. 로그인 화면의 테마를 유지하고,
해설 화면은 `Theme.Narration`과 별도 리소스로 기존 표현을 유지한다.

- 시작 화면 → 로그인 또는 로그인 없이 둘러보기 → 지도 홈 → 정릉 카드의 **해설 시작하기**.
- 지도는 개발용 장소 목록·카드까지 통합했다. 도감은 후속 작업이다. 회원 등록·확인은 위 "서버 회원 확인 흐름"대로 back-develop의 회원 API(PR #26)에 연결했다.
- 기본 해설은 수동 재생한다. 질문 입력 시 해설 정지, 답변 뒤 자동 재개하지 않는다.
- 실제 로그인은 위 Firebase 설정과 PC의 서명 지문 등록이 필요하다.
- Firebase 로그인과 질문 서버의 개발용 인증은 아직 별도다. 개발 토큰을 Firebase 인증 완료로 해석하지 않는다.

이전 임시 홈 대신 지도 홈을 사용한다. 지도 키가 없으면 목록·카드로 확인한다.

### 질문 서버를 붙일 때

서버 저장소의 `backend/AI_API.md`, `ai/INTEGRATION.md`,
`backend/scripts/start_ai_handoff.py` 안내를 따른다. AI 코드가 없는 프론트 브랜치에 서버가 있다고 가정하지 않는다.
Windows에서는 서버가 만든 설정을 디버그 앱 설치 후 아래와 같이 넣는다.

```powershell
powershell -ExecutionPolicy Bypass -File frontend/scripts/push-ai-dev-config.ps1 -ServerRepo '<WSL 안의 서버 저장소 경로>'
```

기본 패키지는 `kr.doggabi.masil`이다. WSL 중계가 필요하면 `-HostPort`를 사용한다.
설정·토큰은 앱 내부 저장소에만 두고 Git·APK에 넣지 않는다. 이 설정은 기존
`kr.doggabi.app` 앱에서 자동 이전되지 않으므로 통합 앱에 다시 주입한다.

### 점검 결과를 구분하는 방법

| 실행 상태 | 확인할 수 있는 범위 |
|---|---|
| 설정 파일 없음 | 화면에 표시된 모의 응답과 UI 분기. 실제 서버·RAG 검증 아님 |
| 합성 답변 서버 연결 | HTTP 요청·결과 표시·출처·receipt·차감 처리. 실제 AI 품질 검증 아님 |
| 실제 RAG 서버 연결 | 실제 모델 답변·출처·지연·실패. 15초 내 앱 수신까지 별도 확인 |

디버그의 현장 확인은 합성 값이며 화면에 안내한다. 정식 빌드는 실제 현장 판정 연결 전까지
해설·질문을 차단한다. 현재 답변 음성은 기기 TTS이며 인물별 음성 합성 연결 완료를 뜻하지 않는다.

### 빌드·검사

macOS/Linux는 `frontend/`에서 실행한다. Windows는 `./gradlew` 대신 `gradlew.bat`을 사용한다.

```sh
./gradlew testDebugUnitTest assembleDebug lintDebug
```

개발 환경의 SDK·JDK 경로는 각자 Android Studio에서 지정한다. 로컬 경로를 공유 설정에 넣지 않는다.


## 지도 통합 점검

예림의 지도 PR #24를 기존 front-develop 로그인·해설·질문 앱에 통합한다. Groovy Gradle·AGP 9.5.0과 `kr.doggabi.masil` 패키지, 로그인·기존 질문 API·해설 리소스는 유지한다.

- 네이버 지도 키는 `NAVER_MAP_KEY_ID` 환경변수 또는 frontend/local.properties에 설정한다. 설정값을 커밋하지 않는다.
- 장소 API는 선택적으로 `SITE_API_BASE_URL`을 같은 방법으로 설정한다. 현재 debug의 개발용 3곳 데이터를 실제 검수 좌표·운영 서버로 간주하지 않는다.
- 인물 목소리(정릉 신덕왕후) 답변 음성은 선택적으로 `VOICE_API_BASE_URL`을 같은 방법으로 설정한다(backend `VOICE_API.md`, Firebase 로그인 필요). 디버그 빌드만 `http://127.0.0.1:포트/`(adb reverse)를 허용한다. 비우거나 로그인 전·서버 실패·질문 후 20초 초과면 기기 TTS로 대신 읽고 화면에 알린다.
- 로그인/둘러보기 후 지도 홈 → 정릉 카드 → 해설 시작하기 → 기존 해설·질문 화면으로 들어간다. 뒤로 가면 지도 후보 선택을 유지한다. 하단 도깨비불도 선택한 장소를 따른다.
- 의릉·심우장은 장소 카드까지 제공한다. 해설·질문은 아직 정릉만 연결하며 다른 장소 선택을 정릉으로 바꿔 재생하지 않는다.
- 마커 선택·카드 표시만으로 음성을 재생하거나 현장 인증·청취율·도감 수집을 생성하지 않는다. 새 질문의 위치는 기존 기기/서버 계약을 사용하고 개발 지도 좌표를 대신 넣지 않는다.
- 지도 키가 없거나 지도 인증에 실패해도 장소 목록·검색·카드로 접근할 수 있다. 내 위치·길찾기·도감·상세·운영 장소 서버와 인물 음성은 별도 구현/검증 범위다.

지도 디자인·이미지 출처와 에셋은 [지도 에셋 안내](design-assets/map/README.md)를 따른다. 기본 해설의 현장 제한 해제 등 제안은 이번 코드 병합으로 확정하지 않으며 확정 PRD를 유지한다.


### 지도와 해설 화면 연결

- 지도 홈과 해설은 같은 `HomeActivity`에서 `HeritageMapFragment`·플레이어를 함께 사용한다. 카드·도깨비불 탭 선택은 플레이어만 열며 자동 재생하지 않는다.
- 미니 플레이어로 줄인 상태에서 지도 이동·확대와 검색을 계속할 수 있다. 다른 장소 마커를 선택해도 현재 해설·질문 대상은 자동 변경되지 않는다. 준비되지 않은 장소의 해설은 기존 안내를 유지한다.
- 질문창 닫기는 같은 재생 지점의 미니 플레이어로 돌아온다. 뒤로 가기는 질문→미니, 펼침→미니, 미니→정지한 지도 순서다. 알림도 같은 홈 화면으로 돌아온다.
- 지도 키 누락·인증·로딩 실패는 기존 지도 상태 안내와 목록 대체를 따른다. 임시 배경 화면으로 전환하지 않는다.
- Figma 기준: `SkAHP6SvNUHzaOEmErJC7Y`, `368:17029`(정릉 미니)·`368:16673`(확장)·`368:17293`(질문). 기존 지도·플레이어 자산을 재사용한다.

# 도깨비마실 Android 앱


## 현재 지도 실행 상태 — 2026-11-04

Android Studio에서 `frontend/`를 열고 Sync → `app` Run → **로그인 없이 둘러보기**로 확인한다. 현재 `feature/front/map-yelim` 로컬 작업 트리에서 네이버 지도와 개발용 정릉·의릉·심우장 마커/카드/검색/목록을 실행할 수 있다. 아래의 최초 SDK 작업 기록은 당시 상태이며 이 절이 현재 상태다.

- **확인 가능:** 실제 지도 배경, 앱 전용 마커와 이름, 사진/이야기꾼 카드, 이름 부분 검색, 전체/왕릉/역사 공간 AND 필터, 이름순 목록과 지도 전환, 검색어 지우기, 목록 새로고침, 회전 후 후보/필터 복원.
- **개발 데이터:** `app/src/debug/assets/sites-dev-v1.json`은 기존 서버 V2의 임시 좌표를 사용한다. 화면에 ‘개발용 데이터 · 임시 위치’가 표시된다. 입구·현장 도착 판정·실제 좌표 검수 자료가 아니다.
- **미연결:** 팀 장소 API, 검수 좌표, 상세/해설 재생·도감 저장·길찾기·마이페이지·다른 탭·사용자 위치. 카드 버튼은 같은 장소의 연결 준비 안내를 보여준다. 마커 선택이 자동 재생·방문·저장을 발생시키지 않는다.
- **데이터 오류 처리:** 전체 응답 검증, 마지막 정상 캐시, 갱신 실패 안내와 조회 시각, HTTP 10초 제한/429 대기, 재시도 중복 방지. 캐시가 없을 때의 오류와 정상 빈 목록, 검색 0건을 구분한다.
- **지도 오류 처리:** 지도 상태와 장소 데이터를 분리했다. SDK 키가 없거나 지도가 실패해도 ‘목록 보기’로 장소를 선택할 수 있다. 지도 타일의 오프라인 제공은 보장하지 않는다.

### 팀 서버가 준비되면 연결하는 방법

지금 별도의 서버 주소를 만들 필요는 없다. 팀에서 실제 공개 장소 API를 준비한 뒤 그 주소와 응답을 [지도 spec](../docs/spec/02-map-location.md)의 제안 계약과 대조한다.

`local.properties`의 기존 SDK 경로와 지도 키를 보존하고 `SITE_API_BASE_URL`에 **실제 HTTPS origin(스킴+호스트+선택적 포트, 경로 없음)**을 설정하면 앱이 `/api/v1/sites`를 조회한다. 환경 변수도 같은 이름을 지원하고 파일보다 우선한다. 설정 변경 후 Sync/재빌드가 필요하다. 실제 주소는 아직 확정되지 않았다.

- debug에서 URL 미설정: 명시적인 개발 fixture 모드.
- debug에서 URL 설정: 실제 HTTP만 사용. 실패할 때 fixture로 몰래 전환하지 않음.
- release에서 URL 미설정/잘못된 설정: 준비 중 안내. 개발 fixture 소스·파일 미포함.
- release에서 PROVISIONAL 수신/캐시 로드: 거부. 상태만 VERIFIED로 바꿔 출하하지 않음.

실제 서버 연결 전 API 완료·검수 정릉 최소 시연 완료로 표시하지 않는다. HTTP 어댑터는 모의 서버로만 검증했다.

### 변경 파일과 검증

- `site/`: `Site`, `SiteResponse`, `SiteApi`, `SiteRepository`, `SiteCache`. debug/release 각각 `SiteSourceFactory`.
- `map/`: `HeritageMapFragment`, `MapViewModel`, `MapSelection`, `SiteMarkerRenderer`, `SiteArtwork`.
- `res/layout`·`layout-land`: 지도 화면과 `item_site_preview`/`item_site_fallback`. 기존 색/글꼴 및 Figma 원본 에셋 재사용.
- Figma 읽기 기준: 카드 `321:3667`, 목록 `119:3365`, 핀 `318:3276`, 사진 출처 `346:3972/3975/3978`, 인물 행 `423:5618/5621`. 파일 편집 없음. 주소·운영시간·거리·이야기 개수는 데이터 근거가 없어 표시하지 않았다. 의릉의 인물은 현재 DTO의 단일 `경종`을 사용하며 Figma의 2인 구성과 차이는 후속 콘텐츠 계약에서 맞춘다.
- 자동 테스트 12건 통과: 엄격한 DTO, debug/release 검수 상태, 검색+분류, 캐시 분리/손상, 실패 후 보존, 단일 요청/종료 후 늦은 결과 무시, 공개 GET, 429, 전체 호출 제한. `./gradlew :app:testDebugUnitTest`.
- debug/release APK 빌드 성공. release ZIP에 `assets/sites-dev-v1.json` 없음 확인. 배포 서명/출시 준비 완료를 뜻하지 않는다.
- API 37 에뮬레이터(1080×1920, 420dpi): guest 진입, 실제 앱 마커→정릉 카드, 분류 3/2/1건, 의릉/심우장 이름·인물·사진, 목록↔지도 후보 유지, 가로↔세로 회전, 검색 0건/지우기, 새로고침 확인. 한글 부분 검색 조합은 JVM 테스트, 실제 입력 UI는 영문 0건과 지우기로 확인했다.
- 지도 Key ID를 비운 별도 테스트 APK에서도 3곳 목록과 정릉 카드가 정상이고 로그인/위치 요청이 없음을 확인했다. 테스트 후 실제 키 설정의 APK로 복원했다.
- 전체 lint는 기존 로그인의 `RestrictedApi` 1건과 `UseAppTint` 2건으로 실패. 새 지도 코드 오류 없음. 기존 인증 파일과 사용자 생성 `gradle/gradle-daemon-jvm.properties`는 수정하지 않았다.

미실행: 실제 서버·검수 좌표·migration, 실제 기기의 NCP 패키지/쿼터 오류·장기 오프라인 복구, 실제 해설/AI 문맥 통합. 자동 테스트와 개발 fixture 시연을 전체 서비스 인수로 확대하지 않는다.

Android Java/XML · minSdk 29 · targetSdk 36 · 패키지 `kr.doggabi.masil`

## 지도 작업 브랜치에서 실행하기

- 작업 브랜치: `feature/front/map-yelim`.
- 기준 앱: 로컬 원격 추적 브랜치 `origin/feat/front/login-yeon`의 `669093de6b846771999458e6220d13aab348aeac`에서 `frontend/`만 가져왔다. 서버·다른 팀원의 화면은 병합하지 않았다.
- 기존 패키지 `kr.doggabi.masil`, Java/XML, 시작 화면과 로그인/둘러보기 흐름을 유지한다. 팀 전체 통합 기준 확정과는 별개인 지도 개발용 기준이다.
- 현재 작업 범위는 Figma 지도 첫 화면의 배치와 네이버 SDK 연결 준비다. 장소 API·마커·검색·마이페이지·도깨비불/도감 화면 연동은 아직 구현하지 않았다.

1. Android Studio의 **File → Open**에서 이 저장소의 `frontend/` 폴더를 연다. 저장소 루트나 `app/` 폴더가 아니다.
2. Gradle 동기화를 완료한다. 이 프로젝트는 Android SDK Platform 36을 사용한다.
3. 실행 구성 `app`과 에뮬레이터(API 29 이상)를 선택하고 **Run ▶**을 누른다.
4. 시작 화면의 **로그인 없이 둘러보기**를 누른다.
5. 검색창·계정 버튼·카테고리·하단 3탭이 있는 지도 화면을 확인한다. 키가 없으면 **지도를 준비하고 있어요**가 표시되는 것이 정상이다.
6. 상단 계정 버튼 → 연결 준비 안내 → **로그인하러 가기**로 시작 화면에 돌아갈 수 있다. 실제 마이페이지 연결은 후속 작업이다.

키 없는 화면 확인에는 `google-services.json`, Google 로그인, 네이버 지도 키가 필요하지 않다. Firebase 설정 파일 없이 로그인 기능을 검증한 것으로 기록하지 않는다. `local.properties`와 Firebase 설정 파일은 Git에서 제외한다. 기존 디버그 서명 키를 삭제하거나 재생성할 필요는 없다.

터미널에서 APK를 빌드하려면 `frontend/`에서 `./gradlew :app:assembleDebug`를 실행한다. Mac에서 Java 경로를 찾지 못하면 다음처럼 Android Studio 내장 JDK를 지정할 수 있다.

```sh
JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ./gradlew :app:assembleDebug
```

APK 경로: `app/build/outputs/apk/debug/app-debug.apk`.

검증 기록(2026-11-04): 이 Mac에서 Android Studio 내장 JDK 25.0.3, Gradle 9.6.0, AGP 9.5.0으로 `:app:assembleDebug --no-daemon` 성공(37개 작업 실행), APK 생성 확인. SDK Platform 36이 없어 설치한 뒤 빌드했다. `gradlew` 실행 권한을 부여했다. Firebase 설정 없는 빌드이며, 에뮬레이터 화면·실제 로그인·지도 표시는 아직 미검증이다. 기존 Gradle 옵션의 사용 중단 경고가 남아 있으므로 빌드 도구 업그레이드는 별도 작업으로 다룬다.

호환성 수정(2026-11-04): 설치된 Android Studio가 지원하는 상한에 맞춰 `frontend/build.gradle`의 AGP를 **9.4.0**으로 낮췄다. Gradle은 [공식 호환 표](https://developer.android.com/build/releases/agp-9-4-0-release-notes)에 맞는 **9.6.0**을 유지했다. 같은 Mac에서 `:app:assembleDebug --no-daemon` 재검증 성공(37개 작업 실행). 위 AGP 9.5.0 기록은 최초 터미널 빌드 이력이며 현재 설정이 아니다. Android Studio에서 **File → Sync Project with Gradle Files** 후 실행한다. IDE 동기화와 에뮬레이터 실행 결과는 별도 확인이 필요하다.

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
| 지도 호스트 및 SDK 연결 준비 | `HomeActivity` / `map.HeritageMapFragment` | 78:2019 |

아직 연결하지 않은 것:

- 서버 회원 등록 API(토큰 검증 + users 저장). 동의·닉네임은 `MemberStore`에 임시 보관한다.
- 비밀번호 찾기(13), 약관 본문.
- 실제 장소 서버/검수 데이터·다른 탭 및 마이페이지 연동. 개발용 마커·검색은 위 현재 상태 참고.

## 글꼴

- 제목: 고운바탕 Bold, 워드마크: 나눔손글씨 붓. 둘 다 SIL OFL 1.1이며 라이선스는 `licenses/`에 있다.
  - 고운바탕은 KS X 1001 한글 2,350자 + 영문·기호, 나눔손글씨 붓은 "도깨비마실" 5자만 남겨 크기를 줄였다.
  - 제목에 이 범위 밖 글자를 쓰면 기본 글꼴로 보인다.
- 본문: Noto Sans KR → Android 기본 한글 글꼴(Noto Sans CJK)을 쓴다.

## 최초 지도 SDK 화면 구현 기록 — 2026-11-04 (이력)

- 시각 기준: [01_BasicMap](https://www.figma.com/design/SkAHP6SvNUHzaOEmErJC7Y?node-id=78-2019). 선택 카드 `78:2431`도 참고했지만 이번에는 구현하지 않았다. Figma는 읽기만 했다.
- 기존 `bg_base/bg_surface/border_default/text_primary/text_muted/accent_dokkaebi` 색과 글꼴을 재사용한다. 검색 높이 52dp, 계정 44dp, 좌우 20dp, 검색-계정 간격 10dp, 칩 간격 8dp, 하단 아이콘 24dp, 중앙 불꽃 30dp/원 60dp를 적용했다.
- 390px 고정 폭을 Android에 강제하지 않는다. 검색창은 남은 폭을 사용하고, 칩은 최소 폭과 내용 크기를 함께 반영한다. 시스템 상태/내비게이션 바는 OS가 그리며 Figma의 가짜 시간·배터리·홈바를 복제하지 않는다.
- 아이콘은 Figma 원본 SVG를 보관하고 투명 PNG(3배, `drawable-xxhdpi`)로 렌더링했다. [에셋 연결 기록](design-assets/map/README.md) 참고.
- Figma 도로 개념도와 임시 핀은 실제 지도/검수 좌표로 사용하지 않는다. 배경은 SDK의 Navi+야간 모드로 연결하며, 지도 연결 전에는 남색 준비 화면을 표시한다.
- 키가 없으면 `MapFragment`를 생성하지 않는다. 키가 있으면 `getMapAsync`와 최초 로딩을 분리하고, 인증 실패 및 10초 표시 지연 안내/수동 재시도를 제공한다. 10초는 UX 초기값이며 GPS·HTTP 타임아웃과 별개다.
- SDK 로고를 유지한다. 카메라 초기 중심은 성북구 일대를 보여주기 위한 viewport일 뿐 마커·입구·AI 허용 지점이 아니다. 마커/거리/현재 위치를 만들어 표시하지 않는다.
- 카테고리는 선택 상태만 저장한다. 검색·내 위치·다른 탭을 누르면 연결 준비 안내를 표시한다. 필터 결과나 재생·도감 저장 성공을 가정하지 않는다. 계정은 임시 안내와 기존 로그인/로그아웃 경로만 제공한다.
- 회전 시 카테고리를 복원하고 SDK 프래그먼트를 재사용한다. 뷰 종료 때 리스너·대기 타이머를 해제하고 오래된 콜백을 무시한다.

### 나중에 지도 키를 연결할 때

[네이버 공식 시작 가이드](https://navermaps.github.io/android-map-sdk/guide-ko/1.html)에 따라 Maps 애플리케이션의 Dynamic Map을 활성화하고 Android 패키지 `kr.doggabi.masil`을 등록한다. Key ID만 사용하며 Client Secret은 앱에 넣지 않는다.

Git에서 제외된 `frontend/local.properties`에 기존 `sdk.dir`을 남겨 둔 채 다음 줄을 추가한다.

```properties
NAVER_MAP_KEY_ID=발급받은_Key_ID
```

환경 변수 `NAVER_MAP_KEY_ID`도 지원하며 로컬 파일보다 우선한다. Gradle Sync 후 앱을 다시 빌드/실행한다. 실제 키를 적용한 에뮬레이터에서 지도 타일 표시와 확대/축소를 확인했다(아래 기록). 북쪽 정렬·지도 장애 복구는 아직 검증하지 않았다. SDK 연결 준비만으로 MAP-S1-02-A 또는 전체 마커 spec 완료로 판정하지 않는다.

### 검증 및 남은 범위

- AGP 9.4.0 / Gradle 9.6.0 / Naver Maps SDK 3.24.0으로 디버그 APK 생성 성공.
- API 37 에뮬레이터(1080×1920, 420dpi)에서 둘러보기 → 지도, 키 없는 안내, 확대 비활성화, 카테고리 선택, 가로/세로 회전 후 선택 복원, 계정 안내 열기/닫기를 확인했다. 세로 화면은 Figma 배치를 따르고 가로 화면은 지도 조작 버튼을 2×2로 배치해 잘림을 방지한다.
- 합쳐진 Manifest에 위치 권한이 없는 것을 확인했다. SDK와 기존 인증 의존성의 네트워크 관련 권한은 포함된다.
- `lintDebug`는 기존 로그인 코드의 오류 3개로 실패했다: `StartActivity.java:176`의 `RestrictedApi`, `activity_email_login.xml:101` 및 `activity_sign_up.xml:147`의 `UseAppTint`. 세 파일은 이번 지도 작업에서 수정하지 않았다. 새 지도 코드의 lint 오류는 없고 레이아웃 최적화 권고 등 경고는 남아 있다.
- 가로/세로의 조작 버튼 컨테이너 종류 차이로 발생했던 상태 복원 충돌을 수정했다. 최종 APK로 위 에뮬레이터 흐름을 다시 통과했다.
- 실제 SDK의 북쪽 정렬·장애 복구 검증, 검수 장소 데이터/API, 마커, 실제 검색, 상세·해설·도감·마이페이지 연동, 위치·길찾기는 후속 작업이다.

### Key ID 적용 후 검증 — 2026-11-04

사용자가 제공한 Key ID를 Git에서 제외된 `local.properties`에 설정했다. 실제 값은 문서에 기록하지 않는다. 기존 `sdk.dir`을 보존했고 환경 변수의 다른 값이 덮어쓰지 않는 것을 확인했다.

- `:app:assembleDebug --no-daemon` 성공, 에뮬레이터에 APK 설치.
- 로그인 없이 둘러보기로 진입해 네이버 야간 지도 타일, 지명, NAVER 로고가 실제 표시되는 것을 확인.
- 준비/실패 안내가 사라지고 확대·축소 버튼이 활성화됨을 확인.
- 확대 전 축척 `1km` → 확대 `500m` → 축소 `1km`로 되돌아오는 것을 확인.
- 지도에 보이는 정릉 등은 네이버 기본 지도 정보다. 앱 전용 마커·장소 API·검색 완료의 증거로 사용하지 않는다.
- 키 적용 후 SDK를 포함한 회전·복귀, 인증 실패·네트워크 장애·재시도 검증은 아직 남아 있다. 앞선 회전 검증은 키가 없는 화면에 대한 결과다.

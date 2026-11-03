# 도깨비마실 지도·위치 상세 명세 — 지도 마커 표시

[지도·위치 PRD](../prd/02-map-location.md) · [공통 기준](../prd/01-common.md) · [작업 백로그](../planning/feature-backlog.md#지도위치) · [SPEC 가이드](../guides/02-spec.md)

## 1. 문서 상태·범위

| 항목 | 내용 |
|---|---|
| 버전·확인일 | 계약 초안 v0.1 · 2026-11-03 / FE 진척 갱신 2026-11-04 |
| 상태 | 개발용 FE 구현·부분 검증. 장소 조회 API 계약·팀 통합·검수 좌표는 미확정이며 실제 서버 연동·서비스 인수는 미완료 |
| 연결 요구 | 지도 PRD v1.2의 MAP01 마커·탐색 후보·실패 대체, D08 장소 ID·콘텐츠, D09 공개 콘텐츠 캐시 |
| 검토 협업 | 예림 지도·좌표, 연주 공개 조회·DB, 원섭 해설 연결, 지훈 공통 화면 상태. 담당자의 실제 검토·작업 수락은 미확인 |
| 이번 구현 단위 | 네이버 지도 초기화 → 공개 장소 조회 → 마커·이름 표시 → 마커 선택 시 같은 장소의 미리보기와 탐색 후보 전달. 지도 실패 시 목록 대체 |
| 우선순위 | 첫 통합은 정릉 1곳으로 실제 연결. 같은 계약으로 정식 출시의 정릉·의릉·심우장 3곳 검증 |
| 범위 밖 | 내 위치·거리·AI 현장 판정, 검색 입력 UI 전체, 상세 콘텐츠 API, 외부 길찾기 실행, 해설 재생, 도감 저장·북마크. 이 기능들의 PRD 의무를 삭제하는 것은 아님 |

**적용 정책:** 마커 표시·탐색에는 로그인과 위치 권한이 필요하지 않다. 마커 선택은 `candidateSiteId`만 바꾸고 재생·대화의 확정 대상을 바꾸지 않는다. 기본 해설은 위치 없이 수동 시작·재개하고 장소와 관계없이 80% 청취 후 도감 수집이 가능하다. AI 질문·답변 음성은 현장 제한을 유지한다. 자동 도착 안내·백그라운드 위치·마커 선택에 따른 자동 재생은 구현하지 않는다.

아래 경로·타입·오류 코드 중 **‘제안’은 새 구현 계약**이다. 기존 코드에서 발견한 API로 인용하지 않는다. 최초 명세 작성 때는 이 문서만 수정했으며, 이후 FE 구현 내용은 아래 날짜별 진척을 따른다.

### 2026-11-04 구현 진척 — 개발 데이터 기준

`feature/front/map-yelim`의 로그인 앱 베이스에 지도 UI·SDK와 아래 FE 구현을 추가했다. **본문의 API는 여전히 팀 합의 전 제안이며, 실제 서버 연결·검수 좌표·통합 인수 완료가 아니다.** 아래 역사적 코드 조사 표와 ‘미실행’ 표제는 문서 작성 당시 기록이고, 현재 실행 범위는 이 절과 frontend README를 따른다.

- `site/SiteResponse`가 전체 응답을 검증한다. 잘못된 필수 값·중복/불명 ID·좌표·분류·schema는 전체 거부하며, release는 PROVISIONAL을 거부한다.
- `site/SiteApi`는 OkHttp 4.12.0으로 공개 `GET /api/v1/sites`를 호출한다. 전체 호출 10초, 자동 연결 재시도/리다이렉트 없음, 응답 최대 1MB, 429 Retry-After 준수. 앱 설정은 HTTPS origin만 받으며 토큰·위치·본문을 보내지 않는다. 공통 HTTP 도구는 팀 통합 시 재검토한다.
- `site/SiteCache`는 환경·base URL·schema별 내부 파일을 검증 후 원자적으로 교체한다. 조회 시각과 이전 정보 여부를 표시하며 새 데이터 실패 시 이전 스냅샷을 유지한다. 저장 실패는 화면 표시 성공과 따로 안내한다.
- `site/SiteRepository`는 한 번에 하나의 조회를 수행하고 종료/새 요청 이후 오래된 결과의 화면·캐시 갱신을 차단한다. `map/MapViewModel`은 회전 중 요청을 유지하며 SDK/뷰를 보관하지 않는다.
- `map/SiteMarkerRenderer`는 ID별 마커를 관리한다. `MapSelection`은 이름 부분 검색+카테고리 AND, 이름순 목록, `candidateSiteId`만 관리한다. 지도/목록 전환에서 조건과 후보를 유지하고 새 데이터에서 사라진 후보는 해제한다. 필터에서 보이지 않는 후보는 카드를 숨기되 후보 ID는 유지한다.
- Figma 카드 `321:3667`·목록 `119:3365`·마커 `318:3276`을 Java/XML로 구현했다. 세로 카드는 하단에, 가로 카드는 오른쪽의 스크롤 영역에 표시한다. 주소·거리·운영시간은 DTO 근거가 없어 추가하지 않았다. 사진/캐릭터는 `SiteArtwork`의 로컬 ID 매핑이며 서버 응답으로 오인하지 않는다.
- `src/debug/assets/sites-dev-v1.json`에 기존 V2 임시 좌표 3곳을 넣었다. debug에서 `SITE_API_BASE_URL`이 비어 있을 때만 이 파일을 사용하고 화면에 개발용/임시 위치를 표시한다. URL이 있으면 HTTP 오류를 fixture로 대체하지 않는다. release 소스셋은 fixture를 포함하지 않으며 미설정이면 준비 중으로 처리한다.
- 선택 이벤트는 해설·AI·도감·방문 상태를 변경하지 않는다. 카드의 해설·저장·상세·길찾기는 해당 장소의 연결 준비 안내만 표시한다. `02-E`와 MAP02/MAP03 완료 아님.

검증: 순수 검증/필터·캐시·공개 HTTP·429/타임아웃·단일 요청/종료 후 응답 차단 12개 테스트 통과. debug와 release APK 빌드 및 release fixture 제외 확인. API 37 에뮬레이터에서 실제 SDK 배경+개발 마커 선택, 카드, 3/2/1 분류, 검색 0건/지우기, 목록/지도 전환, 회전 후 후보 유지, 새로고침을 실행했다. SDK 키 누락 테스트에서도 목록·카드 사용 가능을 확인했다. 전체 lint는 기존 로그인 오류 3건으로 실패했으며 이번 지도 코드의 lint 오류는 없었다.

**미확인:** 실제 공개 API와 인증 없는 접근, 검수 좌표 3곳, 서버 오류 계약·migration, 실제 재생/대화 중 선택 경계, NCP 패키지·쿼터 오류 및 실제 단말별 회귀. M-T01~13의 FE 부분 검증을 실제 서버를 요구하는 M-T02/M-T14 또는 전체 인수 통과로 확대하지 않는다.

## 2. 기존 코드에서 확인한 사실

조회한 것은 로컬 작업 트리와 로컬에 저장된 원격 추적 브랜치다. 원격 fetch·checkout·merge는 하지 않았으므로 GitHub 최신 상태를 보장하지 않는다. PRD는 커밋 이후 사용자 합의를 반영한 작업 트리 기준이다.

| 기준 | 확인 내용 | 구현에 미치는 영향 |
|---|---|---|
| `main` / `91ee4b0` | `frontend/.gitkeep`, 루트 `index.html`·`package.json` 데모. Android 앱·backend 없음 | 현재 main에서 Android 빌드·마커 코드 수정 불가. 통합 베이스부터 확정 |
| `origin/feat/front/login-yeon` / `669093d` | `kr.doggabi.masil`, Java/XML, Groovy Gradle, minSdk 29·target/compileSdk 36, ViewBinding. `HomeActivity`·`activity_home.xml`은 로그인/둘러보기 이후 임시 홈 | 지도 진입 호스트로 재사용 제안. 기존 로그인·비로그인 진입 유지 |
| 같은 로그인 브랜치 | Manifest는 INTERNET 사용, 지도 SDK 의존성·위치 권한 없음. `settings.gradle`은 `FAIL_ON_PROJECT_REPOS` | SDK 저장소는 루트 allprojects 대신 settings의 중앙 repositories에 추가. 마커 작업에 위치 권한 추가 불필요 |
| `origin/feature/front/narration-wonseop` / `e67e21b` | `kr.doggabi.app`, Kotlin DSL Gradle, Java 코드·별도 NarrationActivity 런처. compileSdk 37·targetSdk 36 | 로그인 앱과 패키지·런처·빌드가 다름. 두 앱을 그대로 중첩하지 않음 |
| 같은 음성 브랜치 `site/StoryContent.java` | 정릉 `siteId=JEONGNEUNG`, 임시 `storyId=JEONGNEUNG-01`, 로컬 음원·이미지 사용 | site ID 재사용, story ID를 마커 코드에서 추정·생성하지 않음. 마커 선택으로 정릉 고정 해설을 띄우지 않음 |
| `origin/back-develop` / `b276f55` | Spring Boot 4.1.2·Java 17·Spring JDBC·SQLite·Flyway. `sites`와 3곳 시드 존재 | 기존 sites 확장·조회 사용. 중복 장소 테이블/JPA 도입 불필요 |
| 같은 backend `health/DbHealthController.java` | local 프로필 전용 `GET /api/health/db`, 테이블 목록·siteCount 반환 | 장소 목록 API가 아니며 운영 앱에서 호출하지 않음 |
| `origin/ai-develop` / `e26ab5a`, `origin/feat/back/server-setting-yeon` / `812cd4b` | 확인한 컨트롤러에 공개 장소 목록 API 없음. AI 브랜치에는 `/api/v1/ai`와 `V3__ai_question_requests.sql` 존재 | `/api/v1/sites`는 신규 제안. 마이그레이션 번호를 V3로 예약하면 충돌 |

기존 서버 데이터는 다음과 같다. **좌표는 V2 주석이 명시한 임시값이며 실제 마커·입구·AI 현장 허용 지점으로 검수된 값이 아니다.**

| site_id | name | lat | lng | category | persona | open_hours |
|---|---|---|---|---|---|---|
| JEONGNEUNG | 정릉 | 37.6026 | 127.0104 | 조선왕릉 | 신덕왕후 | NULL |
| UIREUNG | 의릉 | 37.6118 | 127.0571 | 조선왕릉 | 경종 | NULL |
| SIMWOOJANG | 심우장 | 37.5935 | 127.0035 | 근대 문화유산 | 한용운 | NULL |

근거 경로(각 브랜치 내): `backend/src/main/resources/db/migration/V1__init_schema.sql`, `V2__seed_sites.sql`, `backend/src/main/resources/application.yml`, `frontend/app/src/main/java/kr/doggabi/masil/HomeActivity.java`, `frontend/app/src/main/java/kr/doggabi/app/site/StoryContent.java`.

## 3. 구현 설계 제안

### 3.1 SDK와 앱 연결

- 로그인 앱의 `HomeActivity`를 호스트로 유지하고 신규 `HeritageMapFragment` 안에 SDK `MapFragment`를 자식으로 둔다. 실제 통합 패키지가 확정되면 아래 파일 경로를 함께 확정한다.
- 네이버 공식 문서가 안내하는 Maven 저장소는 `https://repository.map.naver.com/archive/maven`, 확인 시점 의존성 예시는 `com.naver.maps:map-sdk:3.24.0`이다. **3.24.0은 연결 실험 후보이며 저장소에 이미 설치된 버전이 아니다.** 통합 Gradle/SDK 환경에서 빌드·실기기 확인 후 고정한다. 현재 프로젝트의 저장소 정책에 맞춰 `settings.gradle`에 등록한다. NCP 패키지 등록과 `com.naver.maps.map.NCP_KEY_ID` 설정도 필요하다. 실제 키는 로컬/CI 설정으로 주입한다. [공식 시작 가이드](https://navermaps.github.io/android-map-sdk/guide-ko/1.html)
- `MapFragment.getMapAsync()`의 `onMapReady()`와 데이터 수신을 독립적으로 처리한다. 지도와 데이터 중 어느 쪽이 먼저 준비돼도 같은 결과가 되어야 한다. 지도 객체 준비는 지도 타일 다운로드 완료의 증거가 아니다. [공식 지도 객체 가이드](https://navermaps.github.io/android-map-sdk/guide-ko/2-1.html)
- 마커는 유효한 `LatLng(lat, lng)`를 먼저 지정한 뒤 지도에 연결한다. 제거 시 `setMap(null)`을 사용한다. 마커 아이콘·이름 캡션을 표시하고 `siteId`로 클릭 대상을 찾는다. Figma의 민트 도깨비불 모티프는 기존 리소스 재사용 가능 여부를 확인해 적용하며, 숫자 인덱스나 화면 이름으로 장소를 식별하지 않는다. [공식 마커 가이드](https://navermaps.github.io/android-map-sdk/guide-ko/5-2.html)
- 첫 표시에서 2곳 이상이면 표시 대상의 bounds에 화면을 맞추고, 1곳이면 해당 장소 중심의 검증된 고정 줌을 사용한다. 상단 검색·하단 카드·탭이 마커를 가리지 않게 여백을 둔다. 실제 dp/줌은 기기 검증 후 확정한다. 사용자가 움직인 카메라는 재조회·화면 회전만으로 초기화하지 않는다. [공식 카메라 가이드](https://navermaps.github.io/android-map-sdk/guide-ko/3-2.html)

### 3.2 상태와 비동기 처리

`MapUiState` 제안: `mapStatus`, `dataStatus`, `sitesById`, `visibleSiteIds`, `candidateSiteId`, `query`, `category`, `cameraState`, `fetchedAt`, `isStale`, `requestGeneration`.

| 상태 축 | 값·표시 | 복구·전이 |
|---|---|---|
| 지도 | `INITIALIZING / READY / FAILED` | READY+유효 데이터에서 마커 표시. FAILED에서도 장소 목록·미리보기 유지 |
| 데이터 | `LOADING / READY / EMPTY / ERROR` | 성공 시 전체 스냅샷 검증·교체. EMPTY는 검색 결과 0건과 구별. 유효한 빈 목록은 이전 마커·후보를 제거하고 새 빈 스냅샷으로 반영 |
| 캐시 | `isStale=true`, 마지막 성공 조회 시각 표시 | 네트워크 실패 시 검증된 이전 목록 유지. 재시도 성공 시 새 목록으로 원자적 교체 |
| 검색 결과 | `visibleSiteIds` 0개 | ‘검색 결과 없음’과 조건 해제 경로. 서버 조회 실패로 만들지 않음 |
| 선택 | 없음 / 유효한 `candidateSiteId` | 마커·대체 목록 선택은 동일 이벤트. 검색에서 숨겨지거나 목록에서 제거되면 후보·미리보기만 해제 |

처리 순서:

1. 진입 시 공개 콘텐츠 캐시를 검증해 즉시 표시하고 네트워크에서 전체 목록을 조회한다. 지도 초기화와 API 호출은 서로 기다리지 않는다.
2. 수신한 JSON을 검증하고 순수 데이터 모델로 변환한다. UI 스레드에서만 지도·뷰를 갱신한다. `siteId → Marker` 맵으로 재조정해 중복을 방지한다.
3. 마커 선택 시 후보 강조·장소 이름/인물 미리보기만 갱신한다. 현재 해설의 `activeSiteId`·`storyId`·대화·청취율을 변경하지 않는다.
4. 검색·카테고리 상태는 동일 데이터에서 이름 부분 일치와 AND 조건으로 계산한다. 카테고리 매핑은 4절을 따른다. 입력 UI 자체는 별도 작업이어도 renderer는 필터된 ID 집합을 받을 수 있게 한다.
5. 탭 이동·뷰 파괴 시 해당 뷰의 마커 연결·리스너 참조를 정리한다. 재생/질문 처리는 D04의 공통 전환 정책에 맡긴다. 회전·복귀 시 후보·필터·카메라를 복원하고 자동 시작·자동 질문 전송하지 않는다.
6. 각 새 조회에 증가하는 generation을 부여한다. 이전 조회의 늦은 성공/실패와 파괴된 뷰 콜백은 새 상태·캐시를 덮어쓰지 않는다. 가능한 요청은 취소하고, 취소 불가능한 결과도 무시한다. 재시도 버튼 연타는 진행 중 1개로 합친다.

## 4. API·데이터 형식 — 신규 제안, 서버/앱 검토 필요

### 4.1 공개 장소 목록

| 항목 | 제안 계약 |
|---|---|
| 메서드·경로 | `GET /api/v1/sites` — 현재 미구현 |
| 인증 | 공개 조회. Firebase 토큰·로그인·현장 판정 불필요 |
| 요청 | 본문·query 없음. 기기 위치·UID를 전송하지 않음 |
| 응답 | `200 application/json`, 전체 장소 배열. 페이지네이션 없음 |
| 검색·필터 | 초기 3곳은 앱에서 처리. 지도 SDK의 주변 POI를 자체 콘텐츠로 합치지 않음 |
| 시간 제한 | 앱 HTTP 전체 요청 10초를 제안. PRD의 ‘위치 측정 10초’와 별개이며 연동 실측 후 확정 |
| 재시도 | 자동 반복 없음. 사용자 재시도와 화면 재진입 시 갱신. 조회 중 중복 실행 방지 |

**형식 예시: 기존 임시 시드를 옮긴 개발 전용 응답이다. 운영 좌표·실제 API 응답·검수 완료를 뜻하지 않는다.**

```json
{
  "schemaVersion": 1,
  "contentVersion": "sites-dev-v1",
  "items": [
    {"siteId":"JEONGNEUNG","name":"정릉","lat":37.6026,"lng":127.0104,"categoryCode":"ROYAL_TOMB","persona":"신덕왕후","coordinateStatus":"PROVISIONAL"},
    {"siteId":"UIREUNG","name":"의릉","lat":37.6118,"lng":127.0571,"categoryCode":"ROYAL_TOMB","persona":"경종","coordinateStatus":"PROVISIONAL"},
    {"siteId":"SIMWOOJANG","name":"심우장","lat":37.5935,"lng":127.0035,"categoryCode":"HISTORIC_SPACE","persona":"한용운","coordinateStatus":"PROVISIONAL"}
  ]
}
```

| 필드 | 타입·필수·제약 | 원본·변환 |
|---|---|---|
| schemaVersion | integer, 필수. 이 계약은 1 | 서버 상수. 미지원 버전은 파싱 실패로 처리 |
| contentVersion | 비어 있지 않은 string, 필수 | 목록 내용·좌표 검수 상태가 바뀌면 변경. 서버의 정규화된 응답 내용 hash 등 생성 방식은 M-O03에서 확정. 요청 시각을 콘텐츠 변경 시각으로 쓰지 않음 |
| items | array, 필수. null 불가, 빈 배열 가능 | 정상적인 빈 데이터와 장애를 구분. 정식 출시 인수에서는 3곳 필요 |
| siteId | string, 필수·유일. `JEONGNEUNG / UIREUNG / SIMWOOJANG` | `sites.site_id` 그대로. 소문자 변환·인덱스 기반 생성 금지 |
| name | 비어 있지 않은 string, 필수 | `sites.name`. 이름 캡션·미리보기 표시 |
| lat / lng | 유한한 JSON number, 필수. 위도 -90~90, 경도 -180~180 | `sites.lat/lng`. WGS84 십진도. 문자열·null·NaN·축 뒤바뀜 금지. 범위 검사만으로 실제 장소 검수 완료로 보지 않음 |
| categoryCode | enum, 필수. `ROYAL_TOMB / HISTORIC_SPACE` | 기존 `조선왕릉 → ROYAL_TOMB`, `근대 문화유산 → HISTORIC_SPACE`. 화면은 ‘왕릉’·‘역사 공간’. 임의 category는 OTHER로 조용히 바꾸지 않음 |
| persona | 비어 있지 않은 string, 필수 | `sites.persona`. 한 명씩 사용 |
| coordinateStatus | enum, 필수. `PROVISIONAL / VERIFIED` | **신규 검수 메타데이터 필요.** 값의 존재만으로 검수한 것으로 간주하지 않음. 근거 URL·확인일·정확한 좌표의 검수 기록과 연결 |

`open_hours`는 현재 NULL이고 이 마커 응답에서는 제외한다. 주소·사진·설명·입구 좌표·storyId·음원 URL도 기존 sites만으로 만들 수 없으므로 포함하지 않는다. 미리보기는 확인된 이름·카테고리·인물까지만 표시하며, 없는 운영시간·거리·‘이야기 N개’를 만들어내지 않는다. 상세/재생 계약 확정 시 별도로 추가한다.

검증 책임:

- 서버는 DB 조회 후 ID·카테고리·좌표·필수 문자열·중복을 검증한다. 손상된 데이터가 있으면 정상 200/빈 배열로 숨기지 않고 아래 오류를 반환한다.
- 앱도 같은 경계를 방어한다. 중복 ID·불명 ID·필수 값 누락·미지원 schema·유효하지 않은 좌표가 하나라도 있으면 새 스냅샷 전체를 거부하고 이전 검증 캐시를 보존한다. 처음 수신한 정상 장소만 조용히 남기는 부분 성공은 이번 초안에서 사용하지 않는다. 알 수 없는 추가 JSON 필드는 무시해 하위 호환을 허용한다.
- 개발 빌드에서만 PROVISIONAL을 ‘개발용 임시 위치’ 표시와 함께 렌더링할 수 있다. 운영 서버·release 앱·release 캐시는 VERIFIED만 허용한다. 실제 자료가 없는데 status만 바꿔 배포하지 않는다. 3곳 검수 전 출시는 차단한다.

### 4.2 오류 계약

아래 HTTP 코드·본문은 신규 제안이며 공통 오류 형식과 합의 후 확정한다. SDK 오류 코드는 우리 서버 HTTP 오류와 다른 영역이다.

```json
{"error":{"code":"SITE_DATA_INVALID","message":"장소 정보를 확인하고 있어요."}}
```

| HTTP / 앱 상태 | 상황 | 화면·복구 |
|---|---|---|
| 200 + 빈 items / `EMPTY` | 실제 조회 결과 0곳 | ‘표시할 장소가 없어요’·재시도. 검색어 0건 메시지와 구분. release 3곳 인수 실패 |
| 503 `SITE_DATA_INVALID` | 좌표·ID·필수 값·category 손상 | 이전 검증 데이터 유지 + 최신 정보 조회 실패 안내. 원본 SQL·스택을 응답에 넣지 않음 |
| 503 `SITE_CONTENT_NOT_READY` | 운영용 좌표 검수 미완료 | 운영 마커 준비 미완료. 개발 시드로 자동 대체하지 않음 |
| 503 `SITE_SERVICE_UNAVAILABLE` | DB 잠금/연결 등 일시 조회 실패 | 검증 캐시 있으면 표시·조회 시각·실패 안내, 없으면 오류·재시도 |
| 500 / 알 수 없는 5xx | 예상하지 못한 서버 실패 | 일반 조회 실패 처리. 상세 내부 오류 비노출 |
| 401·403·404 | 공개 경로 인증/배포 설정 불일치 | 로그인 유도로 해결하지 않음. API 주소·보안 설정 확인 항목으로 기록, 기존 캐시 유지 |
| 429 | 서버에서 요청 제한을 반환한 경우 | Retry-After가 있으면 준수, 즉시 반복 호출하지 않음. 새 사용량 정책을 도입하는 것은 아님 |
| `NETWORK_ERROR / REQUEST_TIMEOUT` | 오프라인·DNS·TLS·전체 요청 제한 초과 | 캐시 또는 다운로드 필요 안내. 수동 재시도 |
| `INVALID_RESPONSE` | HTML·깨진 JSON·필드/좌표 오류·미지원 버전 | 전체 응답 거부·캐시 보존·재시도 |
| `MAP_AUTH_ERROR` | NCP 등록·키·서비스·쿼터 문제 | 지도 대신 같은 장소 목록·미리보기, 지도 재시도. 사용자 로그인·위치 허용으로 우회하지 않음 |
| `MAP_LOAD_DELAYED` | 지도 초기화 지연·타일 미표시 | 무한 로딩 대신 목록 보기 제공. 표시 지연 판단 시간·SDK 관측 방법은 M-O05에서 확인 |

NCP `OnAuthFailedListener`는 인증 실패가 확인된 경우의 신호이며 오프라인 전체를 감지하지 않는다. 목록 조회와 지도 렌더링 상태를 분리하고, 네트워크 단절을 SDK 인증 실패로 단정하지 않는다. SDK 인증 오류의 공식 안내는 [시작 가이드의 인증 실패 처리](https://navermaps.github.io/android-map-sdk/guide-ko/1.html)를 따른다.

### 4.3 앱 내부 이벤트

`onSitePreviewSelected(String siteId)`를 마커·대체 목록이 공유하는 이벤트로 제안한다. 현재 스냅샷에 있는 ID만 받으며 `candidateSiteId`와 미리보기만 갱신한다. 이 이벤트는 방문 기록·저장·해설 재생·AI 요청을 발생시키지 않는다.

‘해설 시작하기’는 후속 상세/선택 계약에서 같은 후보의 실제 이야기 데이터를 조회한 뒤 D03의 전환 확인과 수동 시작으로 연결한다. `siteId + "-01"`로 storyId를 합성하거나 `StoryContent.jeongneung()`을 모든 마커에 재사용하지 않는다. M-O06 해결 전 지도 카드→재생까지 완료했다고 보고하지 않는다.

## 5. 데이터 저장·마이그레이션

| 데이터 | 원본·수명·변경 규칙 |
|---|---|
| 장소 기본 정보 | 서버 SQLite `sites`, 기존 PK 유지. 앱은 읽기만 수행 |
| 마커 좌표 검수 | 새 Flyway migration에서 `marker_source_url TEXT NULL`, `marker_reviewed_at TEXT NULL` 추가 제안. 기존 임시 행은 둘 다 NULL→PROVISIONAL. 검수한 좌표·근거·확인일을 같은 변경으로 UPDATE하고 둘 다 유효할 때 VERIFIED. 컬럼·검수 책임은 연주·예림 합의 필요 |
| 입구·AI 허용 지점 | `sites.lat/lng`를 자동 복사하지 않음. 마커용 좌표와 별도 후속 계약에서 관리 |
| 앱 캐시 | 앱 내부 저장소의 공개 목록 JSON + schemaVersion·contentVersion·마지막 성공 `fetchedAt`(UTC ISO-8601). 검증 후 원자적 교체. 읽기 실패는 폐기 후 네트워크 재조회 |
| 캐시 갱신 | 화면 최초 진입/사용자 새로고침 시 재검사. 갱신 실패 시 기존 데이터와 조회 시각·오프라인/이전 정보 표시. fetchedAt은 기관 자료 확인일이 아님. 캐시 TTL은 미정 |
| 캐시 분리 | base URL·환경·schemaVersion으로 구분. 개발 PROVISIONAL이 release에 섞이지 않게 하고, 호환되지 않는 캐시는 폐기. 앱 데이터 삭제·제거 시 삭제, 계정 데이터와 혼합하지 않음 |
| 지도 뷰 상태 | 후보·필터·카메라는 화면 복원용, 마커 객체 자체를 영구 저장하지 않음. 새 데이터에서 후보 ID가 사라지면 후보만 해제 |

V1·V2는 이미 적용된 migration이므로 수정하지 않는다. AI 브랜치가 V3를 사용하므로 통합 시점의 다음 번호로 `V{next}__verify_site_markers.sql`을 추가한다. 검수되지 않은 좌표·URL·확인일을 채워 넣지 않는다. 공개 장소 캐시는 지도 타일의 오프라인 제공을 보장하지 않는다.

공개 조회에 위치·인증 토큰·대화 원문을 보내지 않는다. 진단에는 동작명·HTTP/SDK 오류 코드·환경·콘텐츠 버전 등 필요한 정보만 남긴다. 서버 secret과 서비스 계정 파일을 앱·문서에 넣지 않는다. SDK 키 ID는 앱 식별용 설정으로 취급하고 실제 패키지 제한·콘솔 설정을 검증한다.

## 6. 구현 시 수정·추가할 파일

**아래 표는 최초 명세의 변경 계획이다.** 이후 생성·수정한 FE 파일은 1절의 구현 진척과 frontend README에서 구분한다. 최초 기존 파일은 표의 해당 브랜치에서 확인했다. FE 경로는 로그인 앱 `kr.doggabi.masil`을 베이스로 한다는 제안에 따른다. 다른 베이스가 합의되면 패키지·Gradle 경로를 한 번에 맞춘다.

| 파일·경로 | 상태·할 일 |
|---|---|
| `frontend/settings.gradle` | 로그인 브랜치 기존. 중앙 repositories에 네이버 저장소 추가 |
| `frontend/app/build.gradle` | 로그인 브랜치 기존. 검증한 지도 SDK·필요한 상태/통신/테스트 의존성, 환경별 설정 주입. HTTP 라이브러리는 M-O01에서 확정 |
| `frontend/app/src/main/AndroidManifest.xml` | 기존 INTERNET 유지·NCP 키 ID metadata 추가. 마커만을 위한 위치 권한·새 런처 추가 금지 |
| `frontend/app/src/main/java/kr/doggabi/masil/HomeActivity.java` | 기존 임시 홈을 지도 호스트로 연결. guest/login 진입 계약·상단 계정 진입 보존 |
| `frontend/app/src/main/res/layout/activity_home.xml` | 임시 안내 영역을 지도 호스트로 교체. 기존 시스템 inset 처리·3탭 공간 유지 |
| `frontend/app/src/main/java/kr/doggabi/masil/map/HeritageMapFragment.java` | 신규 제안. MapFragment·상태 표시·대체 목록·후보 미리보기 연결 |
| 같은 `map/MapViewModel.java`, `map/MapUiState.java` | 신규 제안. 조회 generation·화면 복원·검색/후보 상태. SDK 객체·Activity 참조 보관 금지 |
| 같은 `map/SiteMarkerRenderer.java` | 신규 제안. siteId별 마커 재조정·선택 강조·카메라 초기 맞춤·해제 |
| `frontend/app/src/main/java/kr/doggabi/masil/site/Site.java`, `SiteResponse.java`, `SiteApi.java`, `SiteRepository.java`, `SiteCache.java` | 신규 제안. DTO/검증·공개 조회·캐시·버전 분리. 기존 음성 앱 `kr.doggabi.app.site.StoryContent`와 이름/패키지 통합 검토 |
| `frontend/app/src/main/res/layout/fragment_heritage_map.xml`, `item_site_preview.xml`, `item_site_fallback.xml` | 신규 제안. 지도·로딩/오류·미리보기·목록 대체 UI |
| `frontend/app/src/main/res/values/strings.xml`, `colors.xml`, 마커 drawable | 기존 리소스 활용·문구 추가. 기존 `ic_dokkaebi_flame.xml`은 밀도/선택 상태 적합성 확인 후 사용 |
| `backend/src/main/java/kr/doggabi/server/site/SiteController.java`, `SiteService.java`, `SiteRepository.java`, `SiteListResponse.java` | 신규 제안. 공개 GET, JDBC 조회·검증·category 매핑·DTO. 기존 health API 변형 금지 |
| `backend/src/main/java/kr/doggabi/server/site/SiteExceptionHandler.java` | 신규 제안. 제안 오류 코드와 HTTP 매핑. 공통 handler가 통합되면 중복 생성 대신 사용 |
| `backend/src/main/resources/db/migration/V{next}__verify_site_markers.sql` | 신규 제안. 통합 번호 확인 후 검수 메타데이터·확인된 좌표 추가. V1/V2 변경 금지 |
| `backend/src/test/java/kr/doggabi/server/site/SiteControllerTest.java`, `SiteRepositoryTest.java` | 신규 제안. 공개 접근·응답/오류 계약·SQLite 매핑·검수 상태 검증 |
| `frontend/app/src/test/java/kr/doggabi/masil/site/SiteRepositoryTest.java`, `map/MapViewModelTest.java` | 신규 제안. 응답 검증·캐시·경쟁 결과·필터/선택. 네이티브 지도는 실제 기기에서 별도 검증 |
| `frontend/app/src/androidTest/java/kr/doggabi/masil/map/HeritageMapTest.java` | 신규 제안. 화면 회전·복귀·마커 선택·중복·목록 대체 확인. 자동화 의존성 구성 필요 |

새 데이터 클래스를 만들더라도 확정된 공통 모델이 통합되면 우선 재사용한다. `index.html` 데모를 Android 지도 구현 파일로 수정하지 않는다.

## 7. 검증 계획 — 실제 실행 범위는 1절 진척 참고

| ID | 입력·조건 | 기대 결과 | 방법·요구 |
|---|---|---|---|
| M-T01 | 정릉 1곳, 지도 먼저/API 먼저 각각 완료 | 동일 좌표·캡션·ID의 마커 1개, 예외 없음 | 앱 단위+실기기, MAP01 |
| M-T02 | 검수한 3곳·정상 API | 서로 다른 siteId 3개, 이름/인물 일치·첫 화면 내 표시. 중복·임시 좌표 없음 | 실제 서버+기기, MAP01·D08 |
| M-T03 | guest·위치 거부·GPS 꺼짐 | 지도·마커·미리보기 동일, OS 위치 요청 없음 | 실기기, MAP01·D10 |
| M-T04 | 의릉 마커 또는 목록 선택, 다른 이야기 재생 문맥 존재 | 의릉 후보/미리보기만 갱신. active story·대화·청취율·방문/수집 기록 불변, 자동 재생 없음 | 상태 단위+통합, D03·D04 |
| M-T05 | ‘릉’+왕릉 / ‘심’+왕릉 / 검색어 삭제 | 2곳 / 0곳 / 현재 카테고리 전체. 목록/지도 전환 시 조건·결과 유지 | 순수 필터 단위+기기, MAP01 |
| M-T06 | 빈 items / DB 실패 / 잘못된 HTML | 데이터 없음 / 조회 실패 / 응답 오류를 구별. DB 실패를 200 빈 배열로 만들지 않음 | 서버 계약+앱, MAP01 |
| M-T07 | null·문자열 좌표·범위 밖·중복 ID·불명 category·미지원 schema | 새 전체 응답 거부, 이전 검증 캐시 보존. 좌표 순서 뒤바뀜과 임시→검수 상태 경계도 확인 | 서버/앱 단위, MAP01 |
| M-T08 | 오프라인: 캐시 있음/없음/손상 | 이전 목록+조회 시각 / 다운로드 필요 / 손상 캐시 폐기 후 실패 안내. 지도 타일 없어도 목록 가능 | 기기, D09 |
| M-T09 | NCP 키 누락·패키지 오류·서비스/쿼터 실패·인터넷 단절 | SDK 오류와 API 오류 분리. 목록 대체·수동 재시도, 위치/로그인 강요 없음 | 테스트 설정·실기기, MAP01 |
| M-T10 | 연속 재시도·오래된 응답·뷰 파괴 후 응답 | 동시 중복 요청 방지, 최신 generation만 반영, 캐시/화면 역전·크래시 없음 | 제어된 지연 응답, D04 |
| M-T11 | 회전·탭 복귀·반복 진입 | 마커 중복·리스너 누수 없음, 후보·필터·카메라 복원. 삭제된 후보는 해제, 기존 재생 문맥은 교체하지 않음 | 기기·수명주기 검사 |
| M-T12 | release에 PROVISIONAL 또는 dev 캐시 | 운영 렌더링 거부·준비 미완료 처리. 검수한 VERIFIED만 허용 | 빌드별 계약, D08 |
| M-T13 | 지도 준비가 늦거나 영구 미표시, 목록 API 정상 | 사용자가 목록으로 탐색 가능, 타일 준비를 기다리며 API도 막지 않음 | 지연·네트워크 장애 기기 검사 |
| M-T14 | 기존 DB에 새 migration 적용·재시작 | 기존 site_id·이야기 FK 보존, 검수 없는 행 PROVISIONAL, 검수 갱신 시 contentVersion 변경 | SQLite migration 통합 |

실행 명령 후보: 통합 backend에서 `./gradlew test`, 통합 frontend에서 `./gradlew :app:testDebugUnitTest :app:assembleDebug`, 기기 연결 후 `./gradlew :app:connectedDebugAndroidTest`. 최초 조사 당시 main에는 Gradle 프로젝트가 없었다. 현재 작업 브랜치의 frontend 단위 테스트·APK 빌드는 실행했고, backend 및 connectedDebugAndroidTest는 실행하지 않았다.

실제 증거에는 브랜치/커밋·기기/OS·앱/SDK 버전·API 환경·콘텐츠 버전·정상/실패 스크린샷·요청 결과·미실행 사유를 남긴다. 임시 fixture 마커 렌더링과 검수된 실제 서버 3곳 연결을 별도로 판정한다. 최초 문서 검증은 JSON 예시 구문·링크·코드 대조였으며 이후 실행 결과는 1절과 frontend README에 구분해 기록한다.

## 8. 기존 작업과 연결

| 기존 작업 ID | 이번 마커 spec의 하위 작업 | 선행 조건·완료 기준 | 검증 |
|---|---|---|---|
| MAP-S1-01 | 공개 sites 계약·검수 좌표·ID/category 매핑 확정 | API·통합 베이스·검수 데이터 합의, 실제 GET 예시 확보 | M-T06·07·12·14 |
| MAP-S1-02 | SDK 연결·조회·마커·후보 미리보기 | 실제 정릉 1곳 연결 후 3곳 확대. 마커 선택은 재생하지 않음 | M-T01~05 |
| MAP-S1-03 | 캐시·지도/통신 실패·수명주기·늦은 응답 | 위치 없이 탐색, 목록 대체, 이전 데이터 보존 | M-T08~11·13 |

이 표는 [기능 백로그](../planning/feature-backlog.md)의 작업을 구체화한 것이며 별도 개발 완료·담당 배정을 선언하지 않는다. MAP02 현장 판정과 MAP03 길찾기는 이번 마커 작업 완료로 함께 완료 처리하지 않는다.

## 9. 미정 사항과 착수 판정

| ID | 결정·확인할 사항 | 협의 대상·시점 | 차단 범위 |
|---|---|---|---|
| M-O01 | 로그인/음성 앱의 통합 브랜치·패키지·런처·Gradle/compileSdk, 공통 HTTP·상태 관리 도구. 본문은 로그인 앱 기반 제안 | 원섭·연주·지훈·예림 / 앱 수정 전 | 실제 파일 경로·빌드·SDK 등록 확정 |
| M-O02 | NCP 프로젝트·Dynamic Map 사용·패키지 등록·키 주입, SDK 버전 빌드/기기 호환 | 예림·앱 통합 담당 / 지도 연결 실험 | 실제 배경 지도 표시 |
| M-O03 | GET 경로·응답 envelope·오류 형식·공개 보안 설정·base URL, coordinateStatus 저장 방식·contentVersion 생성, HTTP 10초·캐시 TTL | 예림·연주 / FE·BE 계약 구현 전 | 실제 조회·캐시 버전 호환 |
| M-O04 | 장소별 마커 좌표·근거 URL·확인일 검수와 다음 migration 번호. 입구/AI 허용 지점과 분리 | 예림·연주 / 운영 데이터 배포 전 | 실제 좌표 정확성·VERIFIED·정식 3곳 출시 |
| M-O05 | 마커 asset·선택 상태·줌/여백·접근 가능한 대체 목록, 지도 로딩 지연 판정과 목록 전환 시점 | 예림·앱 담당 / UI 인수 전 | 시각·접근성·실패 복구 인수 |
| M-O06 | siteId→실제 storyId·상세/해설 정보 조회 및 후보→확정 전환 계약 | 원섭·민섭·지훈·예림 / 재생 연결 전 | 카드에서 상세·해설 시작. 단순 마커 표시/후보 선택은 독립 검증 가능 |

착수 가능한 일: 기존 스키마를 이용한 모의 API 계약·순수 검증/필터·SDK 최소 연결 실험. 통합 앱·서버 계약 확정 전 본 spec을 ‘구현 준비 완료’로 표시하지 않는다. 3곳 검수 좌표와 운영 연결 증거 전에는 서비스 마커 표시 완료로 판정하지 않는다. 최근 검색어·북마크·거리 필터는 지도 PRD의 미합의/후속 상태를 유지한다.

## 10. 지도·위치의 후속 연결 경계

| 연결 | 입력 → 출력 | 유지할 기준 |
|---|---|---|
| 상세·기본 해설 | 후보 siteId → 같은 장소의 실제 story·출처·음원 | 현재 임시 StoryContent를 공통 계약으로 오인하지 않음. 기본 해설 위치 제한 없음 |
| 내 위치·거리 | 사용자 요청·기기 위치 → 검수 입구까지 직선거리 | 미확인=0m 금지, 지도 마커 좌표를 입구로 대신 쓰지 않음 |
| AI 현장 확인 | 새 질문·답변 음성 요청 → 통과/범위 밖/확인 불가 | D10. 새 질문에서만 위치 일시 서버 검사·폐기, 기본 해설에는 미적용 |
| 선택 확정 | 후보와 기존 문맥·D03 확인 결과 → 확정 대상 또는 기존 유지 | 지도 핀 선택은 후보, ‘해설 시작하기’는 명시적 확정/재생 요청 |
| 길찾기 | 선택한 카드의 검수 입구 → 네이버 지도 앱, 실패 시 웹 열기 선택·주소 복사·재시도 | 실행만으로 해설 문맥 교체·도착 판정·자동 재생하지 않음 |

## 11. 변경 이력

2026-11-03 v0.1: 기존 지도·위치 개념 계약을 보존하면서 지도 마커 표시 단위로 구체화했다. 로컬 main과 로그인·음성·서버·AI 추적 브랜치를 대조하고, 네이버 Android 공식 가이드를 확인했다. API·추가 파일·검수 메타데이터는 제안으로 구분했다. 실제 코드·API 구현·지도 실기기 검증은 수행하지 않았다.

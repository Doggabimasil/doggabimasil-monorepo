# 지도 라벨 정리 · 한국어 표시 검증

현재 동작 기준은 [방문객 지도 정보 표시 기준](map-wayfinding.md)을 따른다. 아래는 이전 버전의 검증 기록이며, `symbolScale=0` 및 `Navi` fallback 설명은 현재 적용 기준이 아니다. 현재는 스타일이 없거나 실패해도 `Basic`·교통 레이어·한국어 심벌을 유지하고, 팀 발행 스타일 ID를 공유 설정으로 제공한다.

## 후속 변경: 사용자 발행 스타일 적용

최신 요청은 **시·구·동 이름과 사용자가 스타일 에디터에서 추가한 항목을 표시**하는 것이다. 사용자 제공 스타일 `604fed2b-7fcb-414e-8f97-7726916c5820`을 로컬 설정에 적용했다. 아래 기존 검증 표와 이미지는 전체 배경 라벨을 숨긴 이전 버전의 결과이며, 최신 결과는 이 절을 기준으로 한다.

현재 SDK의 심벌 크기는 이름 종류별 필터가 아니므로, 네이버 Style Editor에서 발행한 커스텀 스타일로 세부 가시성을 설정한다. 앱은 `NAVER_MAP_STYLE_ID`를 환경변수 또는 `frontend/local.properties`에서 읽는다.

```properties
NAVER_MAP_STYLE_ID=발행한_My_Style_ID
```

설정 후 APK를 다시 빌드해야 한다. 지도는 한국어로 유지하며 스타일 로드 성공 후 심벌 크기를 1로 복원한다. 스타일 ID가 없으면 기존 전체 배경 라벨 숨김을 유지하고, 로드 실패 시에는 기존 지도로 돌아가 안내한다. 스타일 실패나 화면 종료 뒤의 늦은 콜백은 현재 화면을 변경하지 않도록 처리한다.

### Style Editor 설정 절차

1. [Style Editor](https://style-editor.map.naver.com/)에 접속한다. 콘솔에서는 VPC → Maps → Application Services → Style Editor로 들어간다.
2. Create Map에서 다크 테마로 새 스타일을 만든다. 예: `도깨비마실 행정구역`.
3. 빠른 스타일링 → 심볼 → 기타에서 세부 항목별 가시화를 조정한다. 시·구·동 이름과 필요한 추가 항목을 켠다. 현재 사용자 스타일에는 역 이름과 철도 노선 등도 포함된다. 항목 분류가 불분명하면 지도에서 해당 이름을 클릭해 피킹 메뉴로 분류를 확인한다. 도로 선·지형은 유지한다.
4. 서울·성북구·정릉 주변을 확대/축소하면서 표시 범위를 확인한다. 커스텀 스타일은 앱의 야간 모드·레이어 설정보다 우선하므로 어두운 색상과 실내/건물 표시도 편집기에서 확인한다.
5. Save 후 Publish하고, My Style 메뉴의 My Style ID 확인에서 ID를 복사한다.

근거: [스타일 편집 안내](https://guide.ncloud-docs.com/docs/application-maps-styleeditor-edit-vpc), [Android 적용 및 제약](https://navermaps.github.io/android-map-sdk/guide-ko/2-4.html).

2026-11-07, `assembleDebug` 빌드 성공 후 Pixel_2 / Android 15(API 35) 에뮬레이터에 재설치했다. 기본 화면에서 동대문구 등 구 이름, 확대 화면에서 정릉1동·길음1동·돈암2동 등 동 이름과 정릉역 등 추가 요소가 한국어로 표시됨을 확인했다. 도깨비불·유적지 이름 유지, 정릉 마커 클릭 → 정릉 상세 연결도 확인했다. 시 이름이 나타나는 광역 배율 및 스타일 로드 실패 화면은 이번 실행에서 미확인이다.

- [발행 스타일 기본 화면](images/map-labels/published-overview.png)
- [발행 스타일 동 이름 확대 화면](images/map-labels/published-neighborhood.png)

스타일 ID는 git에서 제외된 `frontend/local.properties`에 있으므로 다른 개발 환경에서도 해당 값을 설정해야 한다.

## 이전 버전 적용 범위

사용자 선택: **지역명·일반 장소명 숨김, 도로 선 유지**. 관련 요구사항: MAP01.

- 지도 SDK의 배경 심벌 크기를 0으로 설정하여 지역명, 일반 장소명, POI 아이콘을 숨긴다. 도로명 글자도 함께 숨겨진다.
- 도로 선, 지형, 지도 축척과 NAVER 출처 표시는 유지한다. 실내 지도와 건물 레이어는 끈다.
- 정릉·의릉·심우장의 도깨비불과 한국어 이름은 앱이 만든 마커 이미지로 표시한다. SDK 캡션도 심벌 크기의 영향을 받아 숨겨지므로 이름을 마커 이미지에 포함한다.
- 지도 생성과 복원 시 언어를 `Locale.KOREAN`으로 지정한다. 기기 언어에 따라 배경 지도에 영어가 섞이는 경로를 없앤다.
- 지도 마커를 누르면 해당 장소 상세를 연다. 선택만으로 해설을 재생하지 않는다.

SDK 설정 근거: [지도 옵션](https://navermaps.github.io/android-map-sdk/guide-ko/2-3.html), [마커](https://navermaps.github.io/android-map-sdk/guide-ko/5-2.html).

## 이전 버전 실행 환경과 결과

2026-11-07, Pixel_2 에뮬레이터 / Android 15(API 35), `kr.doggabi.masil` debug APK. 로그인 없이 둘러보기, 개발용 장소 데이터, 실제 NAVER 지도 타일로 확인했다. 공개 콘텐츠 서버 연동 검증은 포함하지 않는다.

| 확인 | 결과 | 증거 |
| --- | --- | --- |
| 기본 지도: 지역명·일반 장소명 숨김, 도로 선과 세 유적지 마커·이름 유지 | 통과 | [기본 화면](images/map-labels/overview.png) |
| 정릉 주변으로 이동 후 1단계 확대: 축척 500m, 배경 라벨 숨김 및 화면 내 유적지 이름 유지 | 통과 | [1단계 확대](images/map-labels/zoom1.png) |
| 2단계 확대: 축척 200m, 도로 선·정릉 이름 유지, 배경 라벨 숨김 | 통과 | [2단계 확대](images/map-labels/zoom2.png) |
| 정릉 마커 클릭 → 정릉 상세, 해설 자동 시작 없음 | 통과 | [상세 화면](images/map-labels/detail.png) |
| 상세 뒤로가기 → 지도 및 정릉 미리보기 복귀 | 통과 | 에뮬레이터 UI 직접 확인 |
| 앱 재실행 후 한국어 유적지 이름과 라벨 숨김 유지 | 통과 | 재진입 후 확대 화면 확인 |

빌드·정적 검사: 아래 명령 `BUILD SUCCESSFUL`. `git diff --check` 통과.

```sh
./frontend/gradlew -p frontend :app:assembleDebug :app:lintDebug --no-daemon --no-watch-fs --console=plain
```

APK를 에뮬레이터에 재설치했다. 이 작업의 PR·커밋·병합은 아직 진행하지 않았다. 실기기 및 모든 확대 수준 전체 조합은 미확인이다.

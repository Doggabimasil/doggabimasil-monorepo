# 지도 화면 에셋 연결

출처: 팀 Figma `SkAHP6SvNUHzaOEmErJC7Y`, `78:2019` / `Won/MapHeader`, `Won/BottomNav3`, `Won/Map`. 확인일: 2026-11-04.

`get_design_context`가 제공한 원본 SVG를 다운로드하여 그대로 보관했다. SVG 크기·경로·색·필터를 편집하지 않고 Chromium의 SVG 렌더러로 각 SVG 루트만 투명 PNG로 렌더링했다. PNG는 3배 픽셀 해상도의 `app/src/main/res/drawable-xxhdpi/`에 있다. 임시 다운로드 URL을 런타임에 사용하지 않는다. 화면 전체 스크린샷은 구현 에셋에 포함하지 않았다.

| SVG/PNG 이름 | Figma 레이어 | 적용 위치 (`fragment_heritage_map.xml`) | 렌더링 dp |
|---|---|---|---|
| map_search | 318:3316 | searchButton 안 검색 아이콘 | 20×20 |
| map_account | 318:3321 | accountButton, 44dp 버튼 안 10dp 패딩 | 24×24 |
| map_nav | 318:3145 | mapTab | 24×24 |
| map_book | 318:3147 | collectionTab | 24×24 |
| map_glow | 318:3149 | fireTab 효과, 원본 효과 영역 포함 | 108×108 |
| map_fire_ring | 318:3150 | fireTab 원 | 60×60 |
| map_fire | 318:3151 | fireTab 불꽃 | 30×30 |
| map_plus | 318:3292 | zoomIn, 44dp 버튼 안 12dp 패딩 | 20×20 |
| map_minus | 318:3295 | zoomOut, 44dp 버튼 안 12dp 패딩 | 20×20 |
| map_location | 318:3298 | myLocation, 44dp 버튼 안 12dp 패딩 | 20×20 |
| map_compass | 318:3301 | north, 44dp 버튼 안 12dp 패딩 | 20×20 |

지도 미연결 시 확대·축소·북쪽 정렬 버튼을 비활성화(알파 0.45)한다. 디자인의 도로 개념도·예시 핀은 사용하지 않으며, 실제 지도는 네이버 SDK 영역이다. 사진이 필요한 선택 카드는 이번 범위가 아니다.


## 마커·선택 카드·목록 추가

2026-11-04, 원본 Figma 파일 읽기만 수행. Figma URL은 실행 시 사용하지 않으며 모든 미디어는 로컬 리소스다.

| 리소스 | Figma/용도 | 렌더링 |
|---|---|---|
| map_pin_flame.svg → drawable-xxhdpi/map_pin_flame.png | 318:3277, 마커 안 불꽃 | 원본 8.12px를 3배 투명 PNG. 28dp 원 안 8.12dp |
| map_headphones.svg → drawable-xxhdpi/map_headphones.png | 321:3667 해설 버튼 | 원본 20px를 3배 PNG, 버튼 안 20dp |
| drawable-nodpi/site_jeongneung.jpg | 346:3972 정릉 사진 | 원본 바이트 보존, 실제 JPEG에 맞춰 확장자만 정리, 72×72dp centerCrop |
| drawable-nodpi/site_uireung.jpg | 346:3975 의릉 사진 | 동일 |
| drawable-nodpi/site_simwoojang.jpg | 346:3978 심우장 사진 | 동일 |
| drawable-nodpi/persona_sindeok.png | 423:5619 신덕왕후 캐릭터 | 원본 52px, 26dp |
| drawable-nodpi/persona_gyeongjong.png | 423:5622 경종 캐릭터 | 원본 52px, 26dp. 현재 DTO 단일 인물에 맞춰 한 명 표시 |
| drawable-nodpi/persona_han.png | 321:3667 한용운 캐릭터 | 원본 52px, 26dp |

사진 출처/조건은 Figma 팀 출처 노드에 기재된 내용을 아래와 같이 보존하고 앱 카드의 ‘사진 출처 · 이용 조건’에서도 연다. 원본 사진을 새로 조사해 검수 완료했다고 표시하는 자료는 아니다. JPEG 파일 자체는 수정하지 않았고 화면 표시에서만 크롭한다. 캐릭터는 팀 디자인 표현이며 역사 인물의 실제 초상으로 취급하지 않는다.

- 정릉: EO, TAE-SU, [Jeongneung fullview2](https://commons.wikimedia.org/wiki/File:Jeongneung_fullview2.jpg), [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/).
- 의릉: 문화재청/Cultural Heritage Administration, [서울 의릉 경종 능침](https://commons.wikimedia.org/wiki/File:서울_의릉_경종_능침.jpg), [공공누리 제1유형](https://www.kogl.or.kr/info/licenseType1.do).
- 심우장: Jeon Han, Korea.net / Korean Culture and Information Service, [Simujang 20150127 02](https://commons.wikimedia.org/wiki/File:Simujang_20150127_02_(16199373919).jpg), [CC BY-SA 2.0](https://creativecommons.org/licenses/by-sa/2.0/).

원본 사진의 이용 조건은 사진에 적용되며 앱 전체 코드의 라이선스로 확대하지 않는다.

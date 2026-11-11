# MAP-S1-02 프론트 구현·서버 연동

정릉 조회 → 상세 → 이야기 선택 → 명시적 해설 시작을 구현한다.
의릉·심우장은 탐색·상세만 제공하며 별도 대시보드 홈을 추가하지 않는다.
공개 `GET /api/v1/sites`는 서버에 구현되어 있으며, 인증 없이 세 장소와 기본 이야기 정보를 반환한다.
앱의 실제 서버 조회 → 정릉 상세 → 이야기 선택 → 명시적 해설 시작을 내부 에뮬레이터에서 확인했다.
이는 Firebase 인증·합성 위치를 사용하는 내부 통합 검증이며 운영 배포·실제 현장 검증의 완료를 뜻하지 않는다.

## 현재 정책

- 위치 권한 없이 지도·검색·도깨비불·장소 상세·해설 목록을 조회한다.
- 이야기 행은 선택만 한다. 시작 버튼에서 정확한 위치 권한을 확인한다.
- 거부·취소 시 상세·선택을 유지한다. 설정 복귀·늦은 응답으로 자동 재생하지 않는다.
- 위치 권한과 실제 현장 판정은 별개다. 앱의 시작·재개 판정과 서버의 새 질문 presence 검사는 구현되어 있다. 실제 관람 지점·반경을 사용하는 현장 검증은 남아 있다.
- 다른 장소 선택 시 변경 확인 전에는 기존 선택을 유지한다. 재생·대화 세션이 있으면
  취소·기존 해설 복귀로 보존하며, 명시적으로 버리고 변경할 때만 세션을 폐기한다.
- 이야기 전환·청취 자격·도감 저장은 [도감 통합 SPEC](../../docs/spec/06-collection-integration.md)을 따른다.
  현재 지원하지 않는 이야기는 재생을 막으며 저장 성공을 모의 표시하지 않는다. 기본 해설이 미완성인 의릉·심우장의 RAG·답변 음성 검증을 기본 해설 완성으로 표기하지 않는다.

장소 변경·권한 거부·캐시 실패의 후속 구현과 통합 검증은 [MAP-S1-03 기록](map-s1-03-validation.md)을 따른다.

## 공개 조회 계약

`GET /api/v1/sites`, 인증·위치·요청 본문 없음. 회원 전용 도감 API로 대체하지 않는다.

```json
{
  "schemaVersion": 1,
  "contentVersion": "content-version-from-server",
  "items": [{
    "siteId": "JEONGNEUNG",
    "name": "정릉",
    "lat": 37.6021562,
    "lng": 127.0056039,
    "categoryCode": "ROYAL_TOMB",
    "persona": "신덕왕후",
    "coordinateStatus": "PROVISIONAL",
    "story": {
      "storyId": "JEONGNEUNG-01",
      "title": "도성 밖으로 옮겨진 능"
    }
  }]
}
```

예시 좌표는 [OSM 능침 형상](https://www.openstreetmap.org/way/345476687)의 중심을 사용한 지도 표시용 개발 데이터다. 현장 인증·정확한 출입구 실측 좌표가 아니므로 PROVISIONAL 상태를 유지한다. 상세 출처·이용 조건은 [정릉 지도 자료](jeongneung-viewpoints.md)를 따른다.
`story` 생략/null은 장소 탐색만 가능하다. 알 수 없는 이야기 ID는 표시하되 재생하지 않는다.
`JEONGNEUNG` + `JEONGNEUNG-01` 조합만 검수된 앱 내 정릉 음원에 연결한다.
임의 파일 경로나 URL을 서버 응답에서 실행하지 않는다. 상세와 플레이어는 조회된 제목을 공유한다.
현재 공개 응답과 실제 이야기 ID는 [서버 API](../../backend/API.md)를 따른다. 음원 배포·주소/운영정보/출처 필드 확장은 별도 확정한다.

서버 설정 후 HTTP 실패 시 개발 데이터로 바꿔 성공처럼 표시하지 않는다. 기존 캐시가 있으면
오래된 자료임을 표시하고, 캐시 없음·검색 결과 없음·정상 빈 목록·실패를 구분한다.
응답의 이야기 변경/삭제 시 기존 선택으로 임의 재생하지 않으며 권한 대기 중 데이터 교체는
대기하던 재생을 취소한다.

## 모의 서버를 이용한 회귀 점검

다음은 로컬 모의 서버이며 실제 콘텐츠 API 검증이 아니다. 저장소 루트에서:

```sh
python3 frontend/scripts/serve-sites-fixture.py --port 8091 --mode normal
```

다른 터미널에서:

```sh
adb reverse tcp:8091 tcp:8091
cd frontend
./gradlew :app:installDebug -PdoggabiSiteApiBaseUrl=http://127.0.0.1:8091
```

서버를 종료 후 같은 포트로 `--mode empty`, `--mode error`, `--mode malformed`를 실행하고
앱에서 목록 새로고침을 눌러 빈 목록·503·잘못된 응답을 점검한다. 캐시 없는 실패는 앱 데이터를
별도로 초기화한 시험 기기에서 확인한다. 테스트 종료 시 `adb reverse --remove tcp:8091`로 해제한다.
개발 HTTP는 debug의 localhost/127.0.0.1에만 허용한다. release는 HTTPS만 허용한다.
실제 서버 연결은 공통 `-PdoggabiApiBaseUrl=https://...`를 사용한다. 장소 서버만 분리할 때는 `SITE_API_BASE_URL` 또는 `-PdoggabiSiteApiBaseUrl=https://...`로 지정한다. 서버 주소를 생략하면 구성 오류를 표시한다.

## 인수 기준과 완료 표기

- 프론트: 조회 결과의 정릉·이야기 ID 검증, 상세·선택·재생 문맥 연결, 선택만으로 재생 금지.
- 자동 검사: HTTP 경로·헤더·오류 처리, 이야기 누락·미지원·잘못된 형식·캐시 유지 검사.
- 실제 API 조회 결과로 통합 앱 시연: 내부 에뮬레이터에서 세 장소 목록·정릉 상세·선택·해설 시작을 확인했다. 운영 환경 시연은 별도다.
- 실제 현장 판정·세 장소 기본 해설·청취 자격과 도감 저장의 전체 인수는 남아 있다. 부분 통합 검증으로 전체 카드 완료를 표시하지 않는다.
- 권한·상세 복귀 실측: [별도 검증 기록](location-permission-validation.md).

기존 카드의 `docs/prd/map-location.md`, `docs/prd/common.md`,
`docs/prd/development-workflow.md`는 오래된 경로다. 문서 브랜치의 현재 기준은
`docs/prd/02-map-location.md`, `docs/prd/01-common.md`,
`docs/planning/development-workflow.md`이며 위치 없이 해설을 허용하던 문구는 최신 정책으로 대체한다.

## 초기 프론트 변경 검증 결과 (과거 범위)

- `testDebugUnitTest`, `assembleDebug`, `lintDebug` 성공. 단위 테스트 68개, 실패·오류 0개.
- MockWebServer를 통해 공개 경로·인증 헤더 미전송·정릉 이야기 ID 전달 및 debug 전용 로컬 HTTP 허용 확인.
- 시험 서버 네 모드의 응답 확인: normal 200, empty 200, error 503, malformed 200(의도적으로 잘못된 형식).
- 이야기 누락·알 수 없는 ID·다른 장소의 ID 조합은 정릉 음원으로 대체하지 않음을 테스트.
- 이번 추가 변경은 실제 운영 서버·앱 전체 HTTP 시연으로 검증한 것이 아니다. 기존 앱 권한 시연 결과는 별도 기록을 따른다.

# 11주차 공개 장소·이야기 계약 검수

작성: 2026-11-14. MAP-S1-01 / MAP01 / D08 / D09. **현행 구현 관찰과 확장 제안**이며 담당자 합의 완료 문서가 아니다.

## 현재 실제로 연결한 계약

- `GET /api/v1/sites`: 인증·위치 없이 HTTP 200. 테스트용 이야기 seq 998·999, 개인 기록은 응답에 포함하지 않는다.
- 루트: `schemaVersion: 1`, `contentVersion: string`, `items: Site[]`.
- Site: `siteId`, `name`, `lat`, `lng`, `categoryCode`, `persona`, `coordinateStatus`, `story`.
- story: `{storyId, title}` 또는 null. 현재 실제 응답은 아래와 같다.

| siteId | storyId | title | 좌표 상태 |
|---|---|---|---|
| JEONGNEUNG | JEONGNEUNG-01 | 도성 밖으로 옮겨진 능 | PROVISIONAL |
| UIREUNG | UIREUNG-01 | 위아래로 놓인 두 봉분 | PROVISIONAL |
| SIMWOOJANG | SIMWOOJANG-01 | 북쪽을 향한 집 | PROVISIONAL |

[실제 공개 응답](../../frontend/docs/evidence/week11/public-sites.json). DB 응답이 존재한다는 것과 해당 기본 해설 음원이 준비됐다는 것은 다르다. 정릉 외의 기본 해설은 앱에서 준비 중으로 표시한다.

## 선택·실패·캐시의 현재 동작

- 지도·목록·도깨비불은 후보 siteId를 공유한다. 상세와 해설 선택은 해당 장소의 storyId를 함께 사용하며 선택만으로 재생하지 않는다.
- 장소 변경은 공통 저장 흐름이 필요하면 해당 흐름에 위임한다. 취소는 기존 후보 유지, 이전 저장 응답은 ticket 불일치 시 무효화한다.
- API는 한 번에 3곳 스냅샷을 반환한다. 장소별 비동기 조회 API를 시험한 것으로 표현하지 않는다. 저장 응답 역전·repository 종료 후 응답 무효화는 단위 테스트로 검증했다.
- 서버 contentVersion은 공개 필드 변경에 따라 바뀐다. 앱 캐시는 환경/API 주소·schema로 분리하며 fetchedAt은 조회 시각이지 사실 검수 시각이 아니다.
- 갱신 실패 + 캐시 있음: 이전 정보·조회 시각·실패 안내를 함께 표시.
- 갱신 실패 + 캐시 없음: 조회 실패·저장 정보 없음 표시. 검색 결과 0건이나 성공 빈 배열로 취급하지 않는다.
- 정상 응답의 `items: []`, 검색 불일치, 콘텐츠 음원 준비 중은 각각 구분한다.
- 수동 새로고침, single-flight, HTTP 429 재시도 제한이 있다. TTL·운영정보 갱신 SLA는 미합의다.
- 지도·검색·상세·해설 목록은 위치 없이 가능. 해설 시작은 위치 권한 필수(예림 재확인). 예전 카드의 선택적 재생 정책은 폐기된 문구다.

## 빠진 필드와 합의용 제안

아래는 구현·배포하지 않은 제안이다. 기존 API 경로를 바꾸거나 DB 필드를 임의 확정하지 않았다.

| 필요한 데이터 | 제안 최소 구조 | 합의·검수 필요 |
|---|---|---|
| 주소·소개 | `address`, `summary` | 현재 앱 로컬 주소/소개를 서버 소유 데이터로 이관할지 |
| 운영정보 | `visitingInfo: {text, sourceUrl, checkedAt, status}` | 계절별 시간·휴무·입장마감·임시 변경 표현, 확인 담당자 |
| 출처 | `sources: [{title, url, publisher, checkedAt}]` | 사실 근거와 이미지 권리 근거 분리 |
| 사진 사용 조건 | `photo: {url, author, sourceUrl, licenseUrl, modificationNote, reviewStatus}` | 개별 사진 원출처·조건 검수 후 공개 |
| 좌표 | 기존 lat/lng/status + 근거·검수일 | 마커 좌표와 출입구 좌표 구분. 대표점에 VERIFIED만 붙여 입구로 간주하지 않기 |
| 준비 중 | `story`와 별도의 기본 음원 준비 상태 | 공개 이야기 메타데이터와 재생 가능 여부를 원섭과 맞추기 |
| 캐시 갱신 | contentVersion + 수동 갱신 유지, 갱신 주기 추가 | 운영정보 변경 시 버전 갱신·기한·실패 시 표기 |

## 담당자에게 전달할 확인 내용

- 연주·민섭: 위 필드/DB·권한·공개 가능 범위, 좌표와 운영정보 근거를 합의. 개인 API와 공개 API의 접근 제한 유지.
- 지훈: [의릉 질문·사진 조사](../content/uireung-review-2026-11-14.md)의 근거 교차 검토, 저장·버림·취소 통합 확인.
- 원섭: UIREUNG-01·SIMWOOJANG-01의 기본 음원 준비 및 실제 해설 진입 대상 확인. 개발용 합성 현장 인증과 실기기 GPS 판정 검증을 분리.

메시지 발송·팀 승인·배포·PR 병합은 수행하지 않았다. 검증 결과는 [11주차 기록](../../frontend/docs/week11-validation-2026-11-14.md)에 구분한다.

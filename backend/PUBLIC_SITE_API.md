# 공개 장소·운영정보 API 변경안

상태: 로컬 구현·검증 완료, 운영 배포·담당자 승인·PR 게시 전. 기존 API 경로를 유지하는 추가 필드 변경이다. 사용자 요청으로 구현했으며 팀 전체 계약 합의 완료로 간주하지 않는다.

## 응답

`GET /api/v1/sites` — 인증·위치 불필요. 기존 `schemaVersion: 1`, `contentVersion`, `items` 및 모든 기존 장소·이야기 필드를 유지한다. 각 장소에 `visitingInfo`를 추가한다.

```json
{
  "siteId": "JEONGNEUNG",
  "visitingInfo": {
    "siteId": "JEONGNEUNG",
    "name": "정릉",
    "checkedAt": "2026-11-20",
    "seasons": [{"months": [11,12,1], "label": "11~1월", "open": "06:30", "close": "17:30", "lastEntry": "16:30"}],
    "regularClosure": "월요일 휴무",
    "holidayException": "월요일이 공휴일 또는 대체공휴일이면 정상 운영하며, 이후 첫 번째 비공휴일에 쉽니다.",
    "fees": {"individualWon": 1000},
    "sources": {
      "hours": {"title": "궁능유적본부 관람시간", "url": "https://royal.khs.go.kr/ROYAL/contents/R702000000.do"},
      "fees": {"title": "궁능유적본부 관람요금", "url": "https://royal.khs.go.kr/ROYAL/contents/R703000000.do"}
    }
  }
}
```

위는 축약 예시이며 실제 seasons는 12개월을 빠짐없이 포함한다. 완전한 필드·3곳 값의 단일 원본은 [공유 JSON](../docs/content/site-visiting-info-v1.json)이다.

- `seasons`: 월 목록, 기간 표시, 개장·종료, 입장 마감. 심우장 `lastEntry`는 null이다.
- `fees`: individualWon/groupWon/groupMinimum, 일반 내·외국인 적용 연령 배열, 지역·할인율, 무료 연령·기타 대상·수요일 규칙·증빙 안내. 무료인 심우장은 요금 0, 할인 필드 없음.
- `sources`와 `checkedAt`: 운영정보·관람료의 공식 근거와 확인일. 이야기 본문이나 사진 저작권 계약이 아니다.
- 기존 story는 DB seq=1 ID·제목만 반환한다. 개인 기록·본문·음원 경로·인증/위치 정보는 포함하지 않는다.

## 갱신·캐시 기준

- 서버는 공유 JSON을 jar에 포함하고 시작 시 읽는다. 운영정보 수정은 출처 재확인 → JSON과 checkedAt 수정 → 테스트 → 새 jar 배포·재시작 순서다. 별도 관리자 DB 입력 기능은 범위 밖이다.
- 공개 내용·출처·확인일을 포함한 visitingInfo 전체가 contentVersion 해시에 포함된다. 사적인 이야기 본문 수정은 버전에 영향을 주지 않는다.
- 앱은 최초 지도 ViewModel 생성 시 조회하고, 전면 복귀 시 마지막 성공 조회가 6시간 이상 지났거나 이전 응답이 stale/실패이면 재조회한다. 6시간은 이번 구현의 기본 정책이며 PR 검토 시 조정할 수 있다. 전면에 계속 머무는 동안 주기적 폴링은 하지 않는다.
- 기존 single-flight·429 Retry-After·취소/종료 후 늦은 응답 무효화 유지. 실패 시 마지막 성공 스냅샷과 조회 시각을 유지하며 오류와 빈 목록을 구분한다. HTTP ETag/304 협상은 추가하지 않았다.
- 앱 캐시에 방문정보까지 같은 스냅샷으로 저장한다. 서버의 방문정보를 우선 표시하며, 구버전 서버에서 해당 필드가 없으면 같은 공유 원본으로 빌드한 동봉 안내를 사용한다. 이 경우 출처에 ‘앱에 동봉된 안내’를 표시한다.
- 필드가 존재하지만 잘못된 형식·계절·시각·장소 연결이면 전체 응답을 거부하고 정상 캐시를 보존한다. 서버의 새 값을 동봉 값으로 조용히 덮어쓰지 않는다.
- 방문정보는 정기 안내이며 오늘의 실제 개방/임시 휴무를 추정하지 않는다. 임시 변경 정보는 공식 링크로 안내한다.

## 검증 및 배포

2026-11-20: 백엔드 SiteApiTests 6개 통과, bootJar 성공. 프론트 229개 테스트·assembleDebug·lintDebug 통과. 서버 방문정보를 바꿨을 때 버전 변경 및 앱 캐시 복원까지 확인했다.

격리된 임시 DB·loopback ai-demo 프로필에서 jar를 실제 실행해 `/api/v1/sites` 200(3곳 visitingInfo), `/api/v1/members/me` 401을 확인한 후 서버를 종료했다. 외부 AI·Firebase 호출 없음. [HTTP 응답 증거](../docs/handoffs/evidence/public-visiting-api-2026-11-20/local-public-sites.json). 새 임시 DB에는 이야기 시드가 없어 story는 null이며, 운영 DB의 이야기 준비 완료 증거로 사용하지 않는다.

서버 담당자 인계: 이 변경을 검토·병합한 뒤 기존 배포 절차로 새 jar를 배포한다. 공유 JSON은 빌드에 포함되므로 배포 서버에 frontend/docs 경로를 따로 만들 필요 없다. 실제 운영 `/api/v1/sites`의 3개 visitingInfo·출처·요금·바뀐 contentVersion과 개인 API 401을 다시 확인한다. 앱은 업데이트된 빌드에서 확인한다. 아직 운영 서버 변경·새 PR 게시·출시 좌표 검수는 수행하지 않았다.

최종 회귀 검증: 백엔드 전체 164개, 프론트 229개 테스트 통과(실패·오류 0).

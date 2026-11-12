# 장소 북마크 API

도감 수집과 별개로 다시 방문하고 싶은 장소를 저장한다(2026-11-12 사용자 결정).
위치·청취율·AI 질문을 요구하지 않는다. 모든 요청은 Firebase Bearer 토큰과 `@CurrentMember` 공통 판정을 거치며 인증 완료·등록·활성 회원만 허용한다.

| 요청 | 결과 |
|---|---|
| `GET /api/v1/bookmarks` | `{items:[{siteId,name,categoryCode,persona,savedAt}]}`. 최근 저장 순, 0건은 빈 배열 |
| `GET /api/v1/bookmarks/{siteId}` | `{siteId,saved,savedAt}`. 미저장은 false·null |
| `PUT /api/v1/bookmarks/{siteId}` | 본인 장소 저장. 재전송은 최초 저장일 유지, 200 + 저장 상태 |
| `DELETE /api/v1/bookmarks/{siteId}` | 본인 장소 해제. 이미 없어도 200 + false·null |

- 장소 ID는 `JEONGNEUNG`, `UIREUNG`, `SIMWOOJANG`만 허용한다. 모르는 ID는 `404 BOOKMARK_SITE_NOT_FOUND`다.
- UID는 토큰에서만 결정한다. 본문·쿼리의 다른 사용자 ID는 권한을 바꾸지 않는다.
- 결과가 불확실하면 상태를 다시 조회한다. 조회 실패를 미저장으로 바꾸거나 저장 실패를 성공 표시하지 않는다.
- `site_bookmarks`는 V11 마이그레이션으로 추가하며 `(uid,site_id)`당 한 행이다. 북마크는 `collection`, 요약, 청취 기록, 질문 한도를 변경하지 않는다.
- 계정 삭제 시 `users`의 FK cascade로 삭제하고, 기존 전체 SQLite 온라인 백업·삭제 재적용 복원에 포함된다. 로그아웃·계정 전환 후 이전 UID의 UI 결과는 폐기한다.
- 앱은 목록에서 같은 장소로 지도 이동만 한다. 북마크 선택만으로 해설을 시작하거나 도감을 획득하지 않는다.

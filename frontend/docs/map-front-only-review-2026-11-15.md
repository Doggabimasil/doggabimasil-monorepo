# front-develop 기준 지도 변경 분리 및 #130 리뷰 반영

## 기준과 범위

- 기준: `origin/front-develop`의 `dab1a5f` (#130 병합).
- 기존 main 병합 이력은 `backup/map-before-front-only-20261115`에 보관하고 현재 브랜치에서 제외했다.
- 지도 구현 커밋 `52c15a4`의 코드·테스트·관련 자료/검증 문서만 다시 적용했다. backend/ 및 ai/ 변경은 없다.
- 심우장 음원·추천 질문·기본 해설 즉시 시작은 #130에 이미 포함된 기능이며 이번 지도 변경의 산출물로 세지 않는다.
- PR #135는 지도 변경만 비교하도록 갱신한다. 사용자 요청으로 PR 병합은 하지 않는다.

## 상세 전환 중복 수정

목록/검색 추천 행은 `onSitePreviewSelected` → `requestPlaceSelection(id, true)`로 들어간다. 선택 확정 뒤 `thenOpenDetail`에서만 상세를 연다. `applyPlaceSelection()`의 목록 모드별 `openDetail()` 호출을 제거했다. 지도 마커는 기존 미리보기 동작을 유지한다. 취소·오래된 선택 요청에서는 상세 열기를 실행하지 않는다.

## 빌드 검증

- 프론트 단위 테스트 186개 통과(실패·오류·건너뜀 0).
- `assembleDebug`, `lintDebug` 성공. lint 오류 0, 경고 134.
- 공개 조회는 기존 실행 중인 로컬 handoff 서버 사용. 이 PR에 서버 코드를 포함하거나 새 서버의 인증·AI 검증을 완료한 것은 아니다.
- 기존 11/14 검증 문서는 당시 빌드의 이력이다. 그 문서의 main 기반 빌드·서버 테스트를 이번 front-only 브랜치 실행 결과로 혼동하지 않는다.

## 노션에 반영할 진척과 남은 작업

- 목록/검색 추천 상세 이동: #130의 단일 진입 경로에 통합. 실제 UI 결과는 아래 증거에 기록.
- 설치된 네이버 지도: [별도 검증](naver-directions-check-2026-11-15.md)에서 의릉 주소 전달 확인. 직접 경로 계산·출입구 검수는 별도.
- 심우장 기본 해설은 이제 #130에 구현되어 있으므로 기존 ‘정릉만 구현’ 기록은 과거 상태다. 일반 환경 위치 판정·실제 저장·운영정보/출처 API·좌표 검수·팀원 사실 검토는 여전히 후속 항목이다.
- 실물 Android 기기와 물리 키보드 검증, 실제 AI 요청 중 장소 변경, 캐시 쓰기 실패 UI 등은 완료 처리하지 않는다.

## 통합 APK 화면 검증 결과

Pixel_2 Android API 35, 비로그인 공개 지도, 실제 로컬 공개 API로 확인했다.

| 흐름 | 결과 | 증거 |
|---|---|---|
| 목록 정릉 선택 → 상세 | 통과 | [정릉 상세](evidence/map-front-only-2026-11-15/list-jeongneung.txt) |
| 심우장으로 변경 취소 → 정릉 유지 | 통과 | [취소 후 정릉](evidence/map-front-only-2026-11-15/cancel-keeps-jeongneung.txt) |
| 심우장 변경 확정 → 상세 | 통과 | [심우장 상세](evidence/map-front-only-2026-11-15/list-simwoojang.txt) |
| 검색 zzzz → 결과 없음·추천 목록 | 통과 | [빈 결과](evidence/map-front-only-2026-11-15/empty-results.txt) |
| 추천 정릉 선택 → 확정 → 정릉 상세 | 통과 | [추천 선택](evidence/map-front-only-2026-11-15/empty-suggestion-jeongneung.txt) |
| 뒤로가기 한 번 → 3곳 목록·검색어 초기화 | 통과 | [목록 복귀](evidence/map-front-only-2026-11-15/return-after-suggestion.txt) |

목록/추천 선택은 상세를 표시하며 재생 버튼을 누르지 않았다. 중복 메서드 호출 제거는 코드의 단일 호출 경로로 확인했고, UI 검증은 상세 표시와 복귀 결과를 확인한 것이다. UI만으로 내부 호출 횟수를 계측했다고 주장하지 않는다. 실제 기기 검수 및 #130의 심우장 음원 전체 재생 검수는 이번 범위에 포함하지 않는다.

[빌드 결과와 APK 해시](evidence/map-front-only-2026-11-15/build.json)

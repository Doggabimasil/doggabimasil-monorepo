# 11주차 추가 실행 검증

> 현재 브랜치 기준·#130 반영 상태는 [11/15 지도 전용 검증](map-front-only-review-2026-11-15.md)을 참조한다. 이 문서는 11/14 당시 검증 이력이며, 심우장 미구현 등의 과거 상태를 포함한다.

2026-11-14. [기존 검증 기록](week11-validation-2026-11-14.md)에 이어 실제로 실행한 결과다. Pixel_2 / Android API 35 / debug 앱, 로컬 공개 API와 개발용 AI 연결 설정을 사용했다. APK는 기존 기록의 SHA-256 `923ca447073d214675a9e90408cbb9b0ef1a5744c8dbfc49c2b53ebc9a2371e3`과 같다. 이번 추가 검증에서는 제품 코드를 변경하지 않았고 커밋·PR·팀원 검토는 수행하지 않았다.

## 추가로 확인한 결과

| 항목 | 판정 | 실제 결과와 증거 |
|---|---|---|
| 실제 공개 조회 | 통과 | 로컬 서버 `GET /api/v1/sites` HTTP 200. 세 장소와 각각의 이야기 식별자 확인. 운영정보·출처 필드는 여전히 없음 |
| 정릉 재생·일시정지 | 통과(개발 설정) | [플레이어 진행 0:26/2:42](evidence/week11-followup/player-running.png), [0:40 일시정지](evidence/week11-followup/player-paused.txt). 화면과 재생 진행 확인이며 출력 음성을 청취한 검수는 아님 |
| 청취 중 장소 변경 취소 | 통과 | [변경 확인](evidence/week11-followup/listened-change.txt)에서 취소 후 [정릉과 0:40 재생 위치 유지](evidence/week11-followup/listened-cancel.txt) |
| 청취 중 버리기 후 장소 전환 | 통과 | [의릉 전환](evidence/week11-followup/listened-discard.txt), 이전 정릉 미니 플레이어 제거. 이번 시험에서 생성한 청취 세션만 버림 |
| 근사 위치만 허용한 해설 진입 | 통과(차단) | [정확한 위치 권한 요청 안내](evidence/week11-followup/coarse-only-narration.txt), [화면](evidence/week11-followup/coarse-only-narration.png). 해설 자동 재생 없음 |
| 개발 설정 없이 정릉 해설 시작 | 실패(제품 연결 미완료) | 정확한 위치 권한이 있어도 [위치를 확인하지 못했다는 안내](evidence/week11-followup/no-dev-config.png)가 나오고 상세에 머묾. 아래 원인 참고 |
| 의릉 기본 해설 | 미완료 | [이야기 및 시작 버튼 비활성](evidence/week11-followup/uireung-playability.json). 준비 중 상태 자체와 재생 구현 완료를 구분 |
| 도감·AI·다중 장소 서버 자동 테스트 | 통과 | [31개 결과](evidence/week11-followup/backend-tests.json): CollectionApiTests 23, AiCollectionIntegrationTests 3, AiMultiSiteTests 5. 실패·오류·건너뜀 0. 테스트 DB/worker 기반이며 실제 Firebase 로그인·실서비스 생성 검증을 뜻하지 않음 |
| 네이버 지도 설치·외부 진입 | 환경 차단 | 네이버 지도 미설치. 공식 Play 스토어 설치 경로를 열었으나 [Google 로그인 요구](evidence/week11-followup/naver-install-check.png), [UI 기록](evidence/week11-followup/naver-install-check.txt). 미설치 안내는 기존 검증 통과, 설치된 앱의 목적지·복귀는 미확인 |
| 의릉 사진 공식 원출처 확인 | 통과 | 국가유산포털 개별 사진의 공공누리 제1유형 표시 확인. 공식 원본과 Wikimedia 원본 파일 바이트·SHA-256 동일. [증거](evidence/week11-followup/photo-source-check.json), [이용 조건 기록](../../docs/content/uireung-review-2026-11-14.md) |

서버 추가 테스트 명령: JDK 17 환경에서 `./backend/gradlew -p backend test --tests '*CollectionApiTests' --tests '*AiCollectionIntegrationTests' --tests '*AiMultiSiteTests' --no-daemon --console=plain`. 기존 프론트 176개 및 SiteApiTests 4개 결과와 구분한다.

## 미완료의 구체적인 원인

1. **해설 위치 판정의 제품 연결이 없다.** `site/PresenceGate.java`는 정확한 위치 권한 확인 뒤 `DEBUG && 개발 설정 있음`일 때만 ON_SITE를 반환하고, 그 외는 UNVERIFIED다. 이번 지도용 Android 위치 조회 결과를 이 판정이 사용하지 않는다. 개발 설정을 잠시 제거한 실제 시험에서도 차단을 재현했다. 권한 필수 정책과 현장 도착 제한은 별개이므로, 이 문제를 해결할 때 임의로 도착 반경 조건을 추가해서는 안 된다.
2. **의릉·심우장 기본 음원이 연결되지 않았다.** `SiteStory.hasBundledAudio()`는 JEONGNEUNG / JEONGNEUNG-01만 지원하고 `StoryContent`도 정릉 음원만 구성한다. 장소·이야기 조회 성공만으로 세 곳 기본 해설 재생이 완료되지는 않는다.
3. **운영정보·출처 데이터 계약과 표시가 부족하다.** 현재 공개 응답은 siteId/name/lat/lng/categoryCode/persona/coordinateStatus/story이며 운영정보·출처 필드가 없다. 조사 문서가 있어도 실제 서버 응답과 상세 표시가 연결된 것은 아니다.
4. **좌표 검수 문제가 실제로 있다.** 공식 관람 안내 페이지의 지도 마커와 현재 서버 대표점을 비교하면 의릉 약 914.1m, 정릉 약 420.5m 차이가 난다. [좌표·공식 출처·계산 기록](evidence/week11-followup/coordinate-comparison.json). 마커의 용도 차이도 확인해야 하므로 공식 지도점 자체를 출입구로 단정하거나 VERIFIED로 자동 변경하지 않았다. 세 곳 모두 현재 PROVISIONAL이다.
5. **실제 사용자 도감 저장 성공은 미확인이다.** 현재 앱은 비로그인 둘러보기이며 시험 청취량도 저장 조건인 이야기 묶음 80%에 미달했다. 화면의 4%는 기본 음원과 이야기 묶음 기준이 달라 나타난 값이다. 취소·버리기는 실행했지만, 로그인한 사용자의 저장 요청→완료→새 장소 전환 성공까지는 실행하지 않았다. 서버 자동 테스트 통과로 대체하지 않는다.
6. **설치된 외부 앱과 실제 기기 입력·GPS 검수는 남아 있다.** 네이버 지도 설치는 Play 스토어 로그인에서 막혔다. 에뮬레이터 모의 좌표·권한 상태·한글 IME 조합 시험은 실제 현장 수신 및 Mac 물리 키보드의 한영 전환을 대신하지 않는다.
7. **일부 경쟁 상태와 팀원 검토는 미확인이다.** 정상 빈 배열·캐시 쓰기 실패·늦은 응답 무효화는 단위 테스트로 확인했으나 해당 상태를 실제 앱 화면에 주입한 시험 및 실제 AI 요청 진행 중 장소 전환 시연은 남아 있다. 지훈의 질문 근거 검토, 원섭과 동일 이야기 통합 확인도 사람의 검토 기록이 필요하다.

## 복구와 보존

- 임시 이동한 앱의 개발 설정 파일을 복원했다. 정확·근사 위치 권한 모두 허용으로 복구하고 지도 화면으로 돌아왔다. 중단 후에도 재확인했다.
- 기존 시험에서 바꾼 위치 AppOps, 기기 위치 기능, 공개 캐시, 서버 reverse는 원복했다. 앱 데이터 전체 삭제나 실제 저장된 도감 삭제는 하지 않았다.
- 개발 토큰·API 키·원시 사용자 위치는 증거에 저장하지 않았다. 좌표 비교에는 공개 유적지 대표점만 사용했다.

## Notion에 붙여 넣을 검증 결과

실행 환경: 2026-11-14, Pixel_2 Android API 35 에뮬레이터, debug 앱, 실제 로컬 공개 조회 API.

통과: 3곳 조회·상세 전환, 검색·빈 결과 구분, 캐시 있음/없음의 조회 실패 안내, 위치 권한 거부·설정 복귀·근사 위치 해설 차단, 개발 설정에서 정릉 재생·일시정지, 청취 중 변경 취소 및 버리기. 의릉 사진은 공식 개별 원출처의 공공누리 제1유형과 원본 일치를 확인함. 프론트 단위 테스트 176개, 공개 API 테스트 4개, 추가 도감·AI·다중 장소 서버 테스트 31개 통과.

미완료: 개발 설정 없는 해설 위치 판정, 의릉·심우장 기본 음원, 운영정보·출처 API/상세 연결, 목적지 좌표 검수. 공식 지도점과 서버 좌표는 의릉 약 914m·정릉 약 420m 차이 있어 확인 필요.

미확인: 로그인 사용자 도감 저장 성공, 네이버 지도 설치 후 목적지·복귀(현재 Play 스토어 로그인 필요), 실기기 GPS·물리 키보드 한영 전환, 실제 AI 요청 중 장소 전환 및 일부 실패·경쟁 상태 UI 시험, 팀원 교차 검토·PR.

정책 정정: 위치 권한 없이 공개 지도·검색·상세·해설 목록은 이용 가능하나, 해설 시작에는 위치 권한이 필요함. 이 검증 기록으로 전체 완료 체크하지 않음.

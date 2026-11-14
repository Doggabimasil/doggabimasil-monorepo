# 11주차 지도·콘텐츠 검증 기록

> 현재 브랜치 기준·#130 반영 상태는 [11/15 지도 전용 검증](map-front-only-review-2026-11-15.md)을 참조한다. 이 문서는 11/14 당시 검증 이력이며, 심우장 미구현 등의 과거 상태를 포함한다.

확인일: 2026-11-14. 작성 대상: 신예림의 11/9 안건 02·05·10·11·13. 중복된 의릉 사진 카드는 하나로 정리했다. **전체 완료가 아니라 통과·실패·미확인을 분리한 기록**이다. Notion은 직접 수정하지 않았다.

추가 실행 결과는 [후속 검증 기록](week11-followup-2026-11-14.md)을 우선 확인한다. 정릉 재생·청취 중 취소/버리기·근사 위치 차단·사진 공식 원출처 확인을 추가 완료했으며, 개발 설정 없는 재생 차단과 공식 지도점 대비 좌표 차이를 재현했다.

## 기준과 환경

- 예림 재확인: 해설 시작에는 위치 권한이 필수. 권한 없는 지도·검색·도깨비불·상세·해설 목록은 허용. 예전 카드의 “위치 없이 기본 해설 시작”은 수정 대상.
- 작업 기준: `feature/front/map-yelim`, 시작 HEAD `41a57a05dba4357e256087d44e34ed179bb95ca0`. 이번 변경은 로컬 작업이며 새 커밋·PR·검토·병합은 없음.
- macOS / Android Pixel_2 에뮬레이터 API 35 / 앱 `kr.doggabi.masil`, debug 0.1.0.
- 실제 로컬 DB 공개 조회 `GET /api/v1/sites`, HTTP 200, fixture 꺼짐. API 주소를 환경 변수로 주입한 검수 빌드. AI 연결용 app-development.json과 공개 API 빌드 설정은 별개.
- 프론트 176개 단위 테스트 통과, backend SiteApiTests 4개 통과, assembleDebug 성공. lintDebug 오류 0, 경고 134. 경고 전부 해소나 release 적합성을 뜻하지 않는다.
- [빌드 요약·APK SHA-256](evidence/week11/build-summary.json), [최종 APK 상세 화면](evidence/week11/final-detail.png), [최종 실행 기록](evidence/week11/final-smoke.txt). 실제 화면 검수 후 문구 공백·길찾기 제목 및 다이얼로그 dismiss 처리만 보완한 최종 APK도 재빌드·설치했다. 이전 화면 증거는 동일 동작을 검수한 APK이며 최종 제목/공백과 차이가 있을 수 있다.
- 개발용 AI 인증·현장 상태는 합성 데이터이다. 이번에 지도용 실제 Android 위치 수신 경로를 추가했지만 AI/해설 현장 인증을 실제 GPS로 연결했다고 선언하지 않는다. 모의 위치 수신·거리 시험은 실제 현장 방문 증명이 아니다.

## 이번 수정

1. 내 위치 버튼과 상세의 거리 영역에 명시적 위치 요청을 연결했다. 권한 설명/거부/설정 이동/기기 위치 꺼짐/15초 수신 실패 안내, 중지 시 취소, 측정 만료를 처리했다. 근사 위치는 지도에서만 허용하며 해설은 기존 정확한 위치 권한 조건을 유지한다.
2. 지도용 측정은 메모리에만 두고 위치를 서버·로그에 기록하지 않는다. 미확인 때 거리를 표시하지 않으며, 유효한 측정의 직선거리와 미검수 장소 좌표를 구분한다.
3. 목록 선택 후 상세가 열리지 않던 문제, 검색 빈 결과의 추천 장소를 눌러도 선택되지 않던 문제를 수정했다. 장소 변경 확인·취소·저장 위임은 유지했다.
4. 한글 NFC/NFD 비교를 정규화했다. IME가 작성 중인 원본 입력 자체는 바꾸지 않는다.
5. 좌표 검수 전에는 목적지 확인 안내와 주소 검색을 제공한다. 검수 완료 데이터는 네이버 지도 대중교통 목적지로 전달한다. 앱 미설치/실행 실패는 목적지 주소를 남기고 웹 검색을 제공한다.
6. 의릉 공식 출처·사진 조건·질문 10개 및 공개 데이터 계약 현황/제안을 문서화했다.

## 실제 화면·데이터 결과

| 항목 | 결과 | 증거·한계 |
|---|---|---|
| 비인증 공개 조회 3곳 | 통과 | [실제 응답](evidence/week11/public-sites.json), [목록](evidence/week11/public-list.txt). 개인 API 권한 전체 검수는 별도 |
| 정릉·의릉·심우장 상세 정보 전환 | 통과 | [정릉](evidence/week11/jeongneung-detail.txt), [의릉](evidence/week11/uireung-detail.txt), [심우장](evidence/week11/simwoojang-detail.txt). 각 주소·이야기 제목 확인 |
| 변경 취소 시 기존 장소 | 통과 | [변경 확인](evidence/week11/change-dialog.txt), [심우장→의릉 변경 취소 후 심우장 유지](evidence/week11/change-cancel.txt) |
| 준비 중 콘텐츠 | 통과 | 의릉·심우장 상세에 준비 중 안내와 비활성 시작 버튼. 기본 음원 구현 완료와 구분 |
| 이야기 선택만으로 재생 없음 | 통과(화면) | [정릉 선택 상태](evidence/week11/story-selected-no-playback.txt). 선택 표시만 바뀌며 플레이어로 전환하지 않음 |
| 해설 시작의 권한 필수 | 통과 | [권한 없는 시작](evidence/week11/narration-permission.txt), [나중에 선택 후 동일 상세](evidence/week11/narration-permission-cancel.txt) |
| 위치 거부 후 공개 탐색 | 통과 | [권한 없는 지도](evidence/week11/browse-without-permission.txt), [지도 요청 안내](evidence/week11/map-permission-rationale.txt), [시스템 거부 후 안내](evidence/week11/map-permission-denied.txt) |
| 재요청 불가·설정 이동·복귀 | 통과 | [설정 안내](evidence/week11/map-settings-prompt.txt), [앱 설정](evidence/week11/settings-open.txt), [복귀](evidence/week11/settings-return.txt). 자동 재생/조회 없음 |
| 기기 위치 기능 꺼짐 | 통과 | [앱 안내](evidence/week11/location-disabled.txt). 설정은 시험 후 켜짐으로 복구 |
| 위치 수신 제한 시간 실패 | 통과(주입 시험) | [실패 안내](evidence/week11/location-timeout.txt). AppOps 위치 전달을 일시 ignore로 주입한 뒤 15초 제한 확인, 원래 UID foreground 모드로 복원. 자연적인 GPS 음영 실기기 시험은 미확인 |
| 위치·거리 계산 | 통과(모의 위치) | [지도](evidence/week11/location-result.txt), [상세](evidence/week11/location-detail-fix.txt). 모의 정릉 좌표와 서버 대표점이 같아 약 0m. 위치 실패를 0m로 표시한 결과가 아님 |
| 캐시 있음 + 통신 실패 | 통과 | [이전 정보와 실패 동시 표시](evidence/week11/cache-offline.txt). adb reverse만 끊고 서버는 유지 |
| 캐시 없음 + 통신 실패 | 통과 | [조회 실패·저장 정보 없음](evidence/week11/no-cache-offline.txt). 해당 공개 캐시만 임시 이동 후 원복, 전체 앱 데이터 삭제 안 함 |
| 정상 빈 배열·캐시 쓰기 실패·늦은 응답 무효화 | 통과(단위) / UI 미확인 | SiteRepositoryTest, SiteDataTest. 실제 화면 주입 시험과 구분 |
| 한글 정릉·의릉·심우장 검색 | 통과 | [정릉](evidence/week11/korean-keyevents.txt), [의릉](evidence/week11/search-uireung.txt), [심우장](evidence/week11/search-simwoojang.txt) |
| 결과 없음·추천 선택 | 통과 | [결과 없음](evidence/week11/search-empty.txt), [추천 정릉 선택](evidence/week11/suggestion-selected.txt). 성공 0건과 통신 실패를 구분 |
| 주소 검색·외부 앱 없음 | 통과(미설치 분기) | [목적지 좌표 안내](evidence/week11/destination-provisional.txt), [주소 보존](evidence/week11/directions-app-missing.txt) |
| 외부 네이버 앱 실제 길찾기·복귀 | 미확인 | 에뮬레이터에 네이버 지도 미설치. VERIFIED 분기 URI는 단위 테스트, 실제 외부 앱 동작은 실기기 필요 |
| 운영정보·출처 전체 API·상세 표시 | 실패(현재 미구현) | 공개 응답에 해당 필드 없음. 주소·사진 출처는 로컬 UI 데이터. 조사 자료 작성만으로 API 구현 완료 처리하지 않음 |
| 출시용 좌표 | 실패(미검수) | 세 장소 모두 PROVISIONAL. 정릉 지도 보정점과 서버 대표점도 구분 필요. 출시 파서는 PROVISIONAL을 거부 |
| 3곳 동일 이야기 기본 해설 | 정릉 개발 설정에서 재생 확인 / 나머지 미완료 | 의릉·심우장 기본 음원 미준비. 원섭과 통합 시연, 실제 GPS 현장 조건은 미확인 |
| 지훈·원섭 교차 검토 / PR | 미확인 | 사람의 검토·합의·PR을 대신 완료 표기하지 않음 |

## Android 한글 입력 재현

초기 Gboard 설정에는 English (US) QWERTY만 등록되어 있었다. 물리 키보드가 연결된 환경에서 화면에는 글자판 대신 도구막대가 떠 있었다. 앱 오류와 입력기 설정을 구분했다.

1. Gboard Settings → Languages → Add keyboard → Korean → 두벌식 → Done. 영어는 유지했다.
2. 언어 전환키로 한국어 활성화. 도구막대의 Show on-screen keyboard(Alt+K)로 글자판 표시.
3. 화면 키보드에서 `ㅇ ㅡ ㅣ ㄹ ㅡ ㅇ`을 눌러 ‘의릉’ 조합, 검색 결과 1곳 확인.
4. Android 키 이벤트로 정릉(`w j d f m d`), 심우장(`t l a d n w k d`) 두벌식 조합 확인. ADB 한글 문자열 붙여넣기를 조합 시험으로 세지 않았다.
5. Mac 물리 키보드를 손으로 입력하는 end-to-end 한영 전환은 아직 미확인. 키 이벤트 주입 시험과 구분한다. 한국어 키보드는 사용자가 계속 시험할 수 있도록 추가된 상태로 남겼다.

## 남은 작업·백로그

| ID | 다음 작업 | 완료 증거 |
|---|---|---|
| W11-META | 운영정보·소개·출처 API/화면 연결, 필드·갱신 계약 합의 | [계약 초안](../../docs/handoffs/map-public-content-week11.md), 실제 응답과 UI |
| W11-COORD | 세 장소 마커/출입구 좌표 출처·검수 | 좌표 근거·담당자·검수일. 실기기 길찾기 목적지 확인 |
| W11-AUDIO | 의릉·심우장 기본 음원 준비 및 원섭과 같은 이야기 진입 | 3곳별 siteId/storyId/음원·시연 |
| W11-CONTENT | 의릉 질문 10개 지훈 대조. 사진 원출처 확인은 후속 검증에서 완료 | [조사표](../../docs/content/uireung-review-2026-11-14.md), 검토자·날짜 |
| W11-DEVICE | 실제 키보드 한영 전환, GPS 음영, 외부 길찾기. 근사 위치/재생 차단은 후속 검증 통과 | 실기기 모델·OS·입력기·화면 증거 |
| W11-INTEGRATION | 실제 로그인 사용자 저장·AI 요청 중 장소 변경. 청취 중 버리기·취소는 후속 검증 통과 | 지훈·원섭·민섭 공통 문맥과 통합 시연 |

권한은 시험 전의 정확/근사 위치 허용, 기기 위치 켜짐, UID foreground 모드로 복원했다. 서버 reverse 연결과 공개 캐시는 원복했다. 원시 사용자 좌표·개발 토큰·API 키는 이 문서와 증거 파일에 기록하지 않았다. 예시 정릉 위치는 에뮬레이터 시험 좌표다.

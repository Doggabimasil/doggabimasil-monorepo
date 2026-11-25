# 정릉 전체 이야기 청취와 장소 미리보기

2026-11-09 사용자 결정. 기존 기본 해설 1편 기준을 기본 + 골라 듣기 6편의 전체 청취 기준으로 변경한다.

- 정릉 7편의 전체 길이 1,128,720ms 중 902,976ms(80%)부터 직접 저장 가능하다. 각 편을 모두 80% 들어야 한다는 뜻은 아니다.
- 각 음원의 실제 청취 위치에 메타데이터의 `offsetMs`를 더한 고정 타임라인을 사용한다. 서로 다른 음원은 별개로 합산하고, 같은 구간 반복·건너뛰기·일시정지·로딩·AI 음성은 합산하지 않는다.
- 주제 전환 시 구간 시작점을 끊어 인접한 음원 사이의 건너뛴 부분도 세지 않는다. 전체 길이는 재생 중인 한 편의 길이로 바뀌지 않는다.
- 회전·일시정지·기본/주제 전환은 같은 해설 세션의 기록을 유지한다. 계정·이야기·세션 종료·프로세스 종료 시 미저장 기록을 폐기하는 기존 정책은 유지한다.
- 최초 로그인 저장 초안에는 전체 묶음 길이·구간을 복사한다. 기존 수집 항목과 요약 교체는 다시 듣기를 요구하지 않는다.

## 콘텐츠·서버 계약

원본은 패키지의 기본 해설 OGG와 `narration/topics/catalog.json`에 등록된 주제 해설 OGG다. 다음 명령은 외부 API 없이 이 파일들의 길이·순서·SHA-256을 계산한다.

```sh
python3 frontend/narration/build_listening_bundle.py --check
# 음원을 추가·교체한 뒤 두 공개 메타데이터를 함께 갱신할 때만:
python3 frontend/narration/build_listening_bundle.py --write
```

두 산출물:
- 앱 `frontend/app/src/main/assets/collection/jeongneung-listening-bundle.json`
- 서버 `backend/src/main/resources/collection/jeongneung-listening-bundle.json`

저장 요청의 `listening.durationMs`는 묶음 전체 길이, `segments`는 이 타임라인의 실제 청취 구간이다. 서버는 등록된 전체 길이를 다시 검사한다. 프론트와 서버의 이 변경을 함께 통합한 뒤 사용한다. 이전 앱이 기본 음원 길이만 전송하면 새 정릉 수집 자격으로 인정하지 않는다. 기기가 보고한 구간 검산이며 실제 청취·위치 조작 방지의 증명은 아니다.

## 카드 변경

Figma `48:1284`의 기존 사진·색상·폰트·버튼을 유지하고 사용자 요청을 우선 적용했다. 현장 해설 배지와 별도 이야기꾼 행을 제거하고 인물 이름은 장소명 옆, 기존 거리 안내는 상단 메타 정보로 옮겼다. 이미지 64dp, 버튼 48dp, 버튼 간격 8dp, 하단 여백 12dp로 미리보기 높이를 줄였다. 닫기·저장·자세히 보기·길찾기·아래로 밀어 닫기는 유지한다. 실제 거리 계산이나 현장 GPS 판정은 이번 레이아웃 변경으로 구현되지 않는다.

## 의릉·심우장 추가 (2026-11-18)

11/16 회의 결정("의릉 해설이 나오면 도감 청취 기준에 의릉 추가")에 따라, 기본 해설 + 주제 6편 음원이 모두 패키지에 들어온 의릉·심우장도 정릉과 같은 전체 묶음 기준을 쓴다.

| 장소 | storyId | 묶음 파일 | 7편 전체 길이 | 80% 기준 |
|---|---|---|---|---|
| 정릉 | JEONGNEUNG-01 | jeongneung-listening-bundle.json | 1,128,720ms | 902,976ms |
| 의릉 | UIREUNG-01 | uireung-listening-bundle.json | 812,200ms | 649,760ms |
| 심우장 | SIMWOOJANG-01 | simwoojang-listening-bundle.json | 982,380ms | 785,904ms |

- `build_listening_bundle.py`가 세 장소 묶음을 앱 `assets/collection/`과 서버 `resources/collection/`에 같은 내용으로 만든다(`--check`·`--write`).
- 서버 `CollectionListeningPolicy`는 세 묶음을 모두 읽고, 해당 이야기는 묶음 전체 길이로 보낸 청취 기록만 받는다. 앱 `ListeningBundle.load`도 storyId별 묶음을 고른다.
- 이전 앱(의릉·심우장 묶음 없음)은 기본 음원 길이만 보내므로 새 서버에서 두 장소 저장이 거절된다. 앱과 서버를 함께 배포한다.
- 운영 DB에 `UIREUNG-01`·`SIMWOOJANG-01` stories 행이 있어야 저장된다(로컬은 `CollectionLocalSeed`가 넣는다).

> 2026-11-18 인물 말투 음성 재생성(#168) 기준 값이다. 음원을 다시 만들면 `python3 frontend/narration/build_listening_bundle.py --write`로 앱·서버 묶음을 함께 갱신하고 `CollectionApiTests`의 경계 값도 맞춘다.

## 음원 형식 (2026-11-24)

한국어 해설·배경음·추천 답 음성은 영어·중국어와 같은 OGG(Opus, 말소리 32kbps·배경음 48kbps, 모노)다. 효과음만 WAV다.
청취 묶음의 길이(durationMs)는 원래 WAV 길이 그대로 메타데이터(ambience.json·catalog.json)에서 가져오고, 해시는 OGG 파일 것이다.
한국어 음원을 다시 합성하면 `encode_ogg_assets.py` → `build_listening_bundle.py --write` → `build_sentence_sync.py --language ko` 순서로 돌리고,
서버 묶음(`backend/src/main/resources/collection/`)도 같은 내용으로 바뀌므로 서버와 함께 배포한다.


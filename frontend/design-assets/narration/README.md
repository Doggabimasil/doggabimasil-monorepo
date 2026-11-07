# 해설 화면 디자인·에셋

기준은 [MVP Figma](https://www.figma.com/design/SkAHP6SvNUHzaOEmErJC7Y?node-id=38-718)의 **연주 파트**다.

| 화면 | 노드 | 적용 |
|---|---|---|
| 지도 미리보기·장소 상세 | 48:1223, 48:1502 | 길찾기/자세히 보기 → 사진·장소·이야기·해설 시작 |
| 정릉 전체 해설 | 48:1755 | 사진·인물·제목·대본·고정 재생 컨트롤 |
| 지도 위 미니 | 49:1398 | 한 줄 플레이어, 탭하여 펼침 |
| 인물 대화 | 54:2013, 54:2025, 54:2037, 54:2049 | 대기·누르고 말하기·답변·설정, 키보드 입력 전환 |

- `yeon_avatar_sindeok.png`: 위 정릉 화면의 신덕왕후 이미지를 Figma에서 128px로 받아 64dp로 표시한다. 외부 임시 URL을 앱 실행에 사용하지 않는다.
- 장소 사진은 기존 지도 `site_jeongneung.jpg`를 재사용한다. 촬영자·이용 조건·원문 링크는 `SiteArtwork`의 기존 출처 안내로 연결한다.
- 대본은 `frontend/narration/jeongneung_01.txt` 원본을 `syncNarrationTranscript` 빌드 작업으로 assets에 복사한다. 별도 사본을 수작업으로 관리하지 않는다. 시간별 자막 동기화는 구현하지 않았다.
- 가상의 대화·청취율·횟수·도감 수집을 디자인 장식으로 넣지 않는다. 질문 API와 음성의 실제 연결 상태는 기존 런타임 안내를 따른다.
- 장소 카드·미니 플레이어 표시 중 도깨비불을 하단 바 안으로 배치해 패널과 겹치지 않게 한다. 질문·전체 해설에서는 지도 접근성을 숨기고 닫으면 복원한다.

- `yeon_bookmark.png`: 연주 미리보기의 `Icon/bookmark` SVG를 내려받아 같은 모양을 88px PNG로 변환했다. 앱에서는 20dp 아이콘으로 표시한다.
- 지도·상세·재생 연결은 `HeritageMapFragment`와 기존 `NarrationActivity`를 사용한다. 개인 경로·키·임시 Figma URL은 런타임 의존성이 아니다.

음성 대화의 `yeon_voice_portrait/ring/glow/mic/listening/speaking.png`, `ic_voice_keyboard/sliders.png`는 위 연주 프레임의 실제 MCP 에셋을 로컬에 보관한 것이다. SVG 원본은 Android에서 표시할 수 있도록 PNG로 변환했다. 실행 중 임시 Figma URL을 사용하지 않는다. 대기 인물 112dp·테두리 136dp, 마이크 전체 120dp·코어 72dp, 키보드/설정 아이콘 22dp 슬롯을 사용한다. 실시간 음성 인식의 입력 RMS와 실제 답변 음성 재생 상태를 분리하며 답변 파형은 음원의 측정값이 아닌 장식이다.

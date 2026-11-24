# 앱 공통 컴포넌트

화면을 새로 만들거나 고칠 때 아래 기능은 화면 안에서 다시 만들지 말고 공통 코드를 쓴다.
같은 일을 화면마다 따로 하면 코드가 늘고, 화면을 다시 만들 때마다(탭 이동·언어 변경) 같은 일을 반복한다.

| 하려는 일 | 쓸 것 | 비고 |
|---|---|---|
| 앱 자산(json·txt)을 글로 읽기 | `core.AppAssets.text(context, path)` | |
| 자산이 있는지 확인 | `core.AppAssets.exists(context, path)` | 결과를 기억한다 |
| 자산을 파싱한 목록을 여러 화면이 쓰기 | `core.AppAssets.parsed(key, parser, fallback)` | 불변 값만. 화면 언어에 따라 달라지면 key에 언어를 넣는다(`path + "@" + LocalizedContent.tag(context)`) |
| 스트림(파일·HTTP 응답)을 끝까지 읽기 | `core.Streams.utf8(in)` / `core.Streams.bytes(in)` | minSdk 29라 `readAllBytes()`를 쓸 수 없다 |
| OkHttp로 서버 호출 | `core.Http.client()` | 시간 제한 등은 `client().newBuilder()`로 덧붙인다. `new OkHttpClient()`를 새로 만들지 않는다 |
| 화면 언어의 번역 자산·문구 | `site.LocalizedContent.asset / overlay / phrase` | |
| 설정 형태 화면의 카드·줄 | `ui.SettingsRows` | 설정 탭(`MyPageView`)과 설정 하위 화면(`MyPageSettingsActivity`)이 쓴다 |
| 지도 지점 아이콘 | `HeritagePointRenderer.icon(...)` | 종류·크기마다 한 번만 그린다 |
| 화면 안의 부분 보이기·숨기기(창·카드·상세) | `ui.Motion.setVisible(view, visible, Kind)` | 같은 목표로 여러 번 불러도 다시 움직이지 않는다. 애니메이션을 끈 기기는 바로 바뀐다 |
| 화면(액티비티) 전환 | 테마의 `Animation.Masil.Activity` | 두 테마에 들어 있어 새 화면은 따로 할 일이 없다 |
| 하단 탭 전환 | `R.animator.masil_tab_in / masil_tab_out` | fade through |
| 상태 표시줄·내비게이션 영역 여백 | `ui.SystemInsets` | |
| 비밀번호 보기, 입력칸 상태, 진행 버튼, 상단 알림, 사진 앱바 | `ui.PasswordToggle`, `ui.TextFieldState`, `ui.LoadingButton`, `ui.TopToast`, `ui.PhotoAppBar` | |

## 측정 (2026-11-24, 에뮬레이터 Pixel 2·Android 15, 디버그 빌드)

홈(지도) 화면을 만드는 동안의 메인 스레드 시간. 측정용 로그는 커밋하지 않았다.

| 구간 | 바꾸기 전 | 바꾼 뒤 |
|---|---|---|
| 앱을 새로 켜고 홈을 처음 만들 때(첫 설치 실행 제외 2~3회) | 약 1.6~1.8초 | 약 1.2~1.4초 |
| 지도 지점 아이콘 준비(처음) | 150~600ms | 80~190ms |
| 같은 실행 안에서 홈을 다시 만들 때(언어 변경) 지도 지점 읽기·아이콘 | 매번 다시 읽고 15개를 다시 그림 | 0ms |

남은 큰 구간은 홈 화면 배치 읽기(`activity_narration`, 약 350~450ms)와 지도 화면 배치(약 160~260ms)다.
질문 화면처럼 처음에 숨겨 둔 부분을 `ViewStub`으로 늦게 만드는 것은 `NarrationActivity`의 view 연결이 많아 별도 작업으로 남긴다.

에뮬레이터 값이라 회차마다 흔들림이 크다(±200ms). 실제 기기 측정은 하지 않았다.

# 원섭: GitHub에서 받아 정릉 RAG 연결하기

수요일 내부 연결용이다. 실행 코드와 정릉 자료·색인·경로 설정 도구를 저장소에서 함께 받는다. 원섭은 추가 자료 파일을 민섭에게 요청하지 않고 아래 순서로 시작할 수 있다. 서버용 Gemini 키는 Git이나 앱에 포함하지 않고 서버 환경으로 주입한다.

## 1. 기존 앱 작업을 보존하고 서버 폴더 따로 받기

기존 `feature/front/narration-wonseop`의 UI·커밋을 보존한다. 공통 앱 기반·Gradle을 확인하고 `front-develop` 대상 UI PR을 리뷰·승인·병합한 뒤 API 앱 연결용 새 브랜치를 만든다. 서버를 받기 위해 기존 앱 폴더를 초기화하거나 브랜치를 바꾸지 않는다.

서버는 새 폴더로 저장소를 clone하고 이 변경이 포함된 AI 작업 브랜치를 받는다. AI 파트 병합 후에는 최신 `ai-develop`을 사용한다. 문서는 GitHub로 읽는다.

## 2. 원섭 Windows 준비(WSL2)

앱은 기존 Windows Android Studio에서 계속 개발하고, 서버만 WSL2의 Ubuntu에서 실행한다. 이 실행기를 Windows PowerShell/Python에서 직접 돌리는 방식은 지원하지 않는다.

1. 관리자 PowerShell에서 `wsl --install -d Ubuntu`를 실행하고 안내에 따라 재부팅한다. Ubuntu를 처음 열어 Linux 사용자/암호를 만든다. `wsl -l -v`에서 Ubuntu가 VERSION 2인지 확인한다. 자세한 설치 조건은 [Microsoft WSL 설치 안내](https://learn.microsoft.com/ko-kr/windows/wsl/install)를 따른다.
2. **Ubuntu 터미널**에서 의존성을 설치한다.

```sh
sudo apt update
sudo apt install git python3 python3-venv python3-pip openjdk-17-jdk curl
```

3. Ubuntu의 홈 디렉터리 아래 새 폴더에 비공개 저장소를 clone한다. Windows 앱 작업 폴더나 `/mnt/c/` 아래 기존 프로젝트를 서버 폴더로 재사용하지 않는다. Linux 파일 권한이 적용되는 폴더가 필요하다. GitHub 비공개 저장소 인증에는 본인 계정의 SSH/credential manager를 사용하고 토큰을 URL에 붙이지 않는다.
4. `python3 --version`은 3.11 이상인지 확인한다. 여러 JDK가 설치되어 있다면 JDK 17로 JAVA_HOME을 선택한다. `java -version`이 17인지 확인한다. 이후 아래 명령은 모두 Ubuntu 터미널에서 실행한다.

WSL2 설치·서버 실행·Windows 브라우저의 localhost 접근·Android 연결은 각각 확인한다. 이 저장소의 현재 실행 검증은 macOS에서 했으며 원섭 Windows/WSL2·실기기는 미검증이다.

## 3. 처음 실행하기

지원 환경은 macOS/Linux의 Python 3.11 이상·JDK 17·curl이다. 첫 설치에는 Python 패키지·Gradle 의존성을 받는 인터넷 연결이 필요하다. Windows 직접 실행은 검증하지 않았다.

팀의 서버용 Gemini 키를 `GEMINI_API_KEY` 또는 저장소 밖 0600 일반 파일을 가리키는 `GEMINI_API_KEY_FILE` 중 하나로 설정한다. 키 값을 채팅·명령 인자·Git·앱 설정에 넣지 않는다.

저장소 루트에서 실행한다.

```sh
python3 backend/scripts/start_ai_handoff.py
```

도구가 이 저장소의 정릉 자료를 대조하고 Python 실행 환경·서버 jar·전용 DB·내부 이야기 매핑·로컬 테스트 인증값을 준비한다. 컴퓨터마다 달라지는 경로는 실행 위치에서 계산한다. 일반 개발 DB나 기존 자료 원본을 덮어쓰지 않는다. 첫 빌드가 끝나기 전에 이 명령을 중복 실행하지 않는다.

Gemini 키·모델 요청 없이 자료/환경 준비 상태만 확인하려면 다음을 사용한다. 모델 답변 품질이나 앱 실행을 검사하는 명령은 아니다.

```sh
python3 backend/scripts/start_ai_handoff.py --check-only
```

준비 완료 후 출력되는 앱 개발 설정 파일을 확인한다. 그 파일의 base URL·개발용 Bearer 토큰·siteId/storyId·합성 현장값을 앱의 **디버그 환경 설정**에 연결한다. 사용자 UID·날짜·API 키를 앱 코드에 고정하지 않는다. UUID는 새 작업마다 만들고 위치 측정 시각은 전송 시점 UTC로 채운다. 현재 `recentTurns=[]`를 사용한다. 설정 파일은 Git에서 제외되며 다른 프로젝트/사용자와 공용 로그로 공유하지 않는다.

종료는 실행 터미널에서 Ctrl+C다. 재시작은 같은 명령을 사용하고 수신 확인 완료 여부와 결과 수명을 기존 API 계약에 맞춰 처리한다.

## 4. Android에서 PC 서버에 연결하기

서버는 PC의 loopback에서만 열린다. 다른 컴퓨터가 인터넷 주소처럼 접근하는 서버가 아니다. USB 디버깅 기기를 PC에 연결하고 Android SDK의 adb로 터널을 연다.

```sh
adb reverse tcp:8080 tcp:8080
```

그 기기의 디버그 앱 base URL을 `http://127.0.0.1:8080`으로 지정한다. 여러 기기가 연결됐으면 adb의 `-s`로 대상 기기를 선택한다. 앱에는 INTERNET 권한과 **디버그용 localhost HTTP 허용**이 필요하다. 정식 앱에 개발 토큰·합성 현장값·HTTP 예외를 넣지 않는다. 포트를 변경했다면 터널과 앱 주소도 같은 값으로 맞춘다.

Windows에서는 먼저 Windows 브라우저로 `http://127.0.0.1:8080/openapi/ai-api.json`이 열리는지 확인한다. 그다음 **Windows의 Android SDK adb**로 위 reverse 명령을 실행한다. [Microsoft의 WSL localhost 안내](https://learn.microsoft.com/ko-kr/windows/wsl/networking)에 따른 경로이며 해당 PC에서 확인이 필요하다. 서버의 loopback 바인딩을 풀어서 우회하지 않는다.

실제 기기 시험은 원섭 앱을 받아 수행해야 하므로 서버 실행 성공과 구분한다. [Android의 로컬 서버 접근 안내](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server)·[네트워크 보안 설정](https://developer.android.com/privacy-and-security/security-config)을 참고한다.

## 5. 무엇이 실제이고 무엇이 개발용인가

| 구분 | 이번 내부 연결 | 운영 연결 때 교체/검증 |
|---|---|---|
| RAG | 정릉 37문서·27출처·768차원 색인과 설치형 엔진. 실제 Gemini 요청 | 자료/모델 변경 후 품질 확인 |
| 자료 수집·보강 | 민섭·예림. 본문/출처/ID/anchor를 유지한 선별 파생본 | 이용 조건·공개 범위·승인 |
| 인증 | loopback 전용 개발 토큰·합성 회원 | 연주 공통 Firebase 검증 |
| 장소/이야기 | JEONGNEUNG / integration-jeongneung-01. 내부 전용 DB의 합성 매핑 | 실제 stories 관계와 검수 콘텐츠 |
| 현장 | 개발 시뮬레이션 위치. 실제 방문 인증 아님 | 실측 허용 지점·반경·정확도/신선도 |
| 주소 | 해당 PC와 USB 연결 기기의 localhost | 팀이 정할 배포 주소·TLS |

콘텐츠/manifest의 공개 승인값은 false로 유지한다. 내부 override는 승인 변경이 아니다. 15초·Top 4·생성 최대 2회·임베딩 최대 1회·자동 재시도 없음은 그대로다. 외부 모델 호출에는 프로젝트의 실제 할당량·비용이 적용된다. 개인 실험 코드·평가 문항/정답·이전 생성 답변·비밀키는 전달 콘텐츠에 없다.

## 6. 앱에서 확인할 완료 기준

1. **최소 목표:** 원섭이 자료·출처·구성안으로 정릉 2~3분 대본을 작성하고 사실/출처를 검수해 음원을 만든다. 실제 앱에서 시작·일시정지·중단 지점 재개와 소리 출력을 확인한다.
2. **질문 연결:** 질문 → 정상 답변 글자·출처 표시 → 표시 준비가 되면 receipt. 자료 밖 질문의 글자 보류와 중복 차감 방지도 확인한다. 음성 완료를 기다려 receipt를 보내지 않는다.
3. **최종 목표:** 기본 해설 → 질문 → 글자·출처 → 정상/부분 답변 음성을 연속 시연한다. 보류·거절·명확화는 글자만, 질문 중 해설 정지, 답변 후 자동 재개 없음, 취소·15초 초과의 늦은 결과 폐기를 확인한다. 개발용 인증/위치 사용 범위를 기록한다.

API 공개 필드·오류는 [API.md](API.md), 상세 수신/재시도/음성 경계는 [HANDOFF.md](HANDOFF.md)를 따른다. 실행 실패 시 단계·오류 코드를 공유하고 키·개발 토큰·대화 원문은 제외한다. 이 도구는 배포·출시·최근 대화·신고/요약·원섭 앱의 실제 실행을 완료시키는 도구가 아니다.


## 7. 준비 검증 기록(2026-11-03)

- macOS·Python 3.14.7·Temurin JDK 17.0.21에서 Python 연결 검사 30/30 통과(기존 11 + 실행기 19).
- 공백을 포함한 경로에 새로 clone해 설치·bootJar·실행기·실제 Spring HTTP와 설치형 worker를 연결했다. **공급자만 가짜 응답**으로 대체해 정상/근거 부족·출처·중복 전송/receipt·차감·재시작 토큰/HMAC 유지·전용 DB·종료·생성 파일 Git 제외 등 29개 조건을 확인했다. 실제 키·모델 호출은 0회다.
- 첫 새 clone 검사에서 JDK 속성의 “OpenJDK 64-Bit”를 Java 버전으로 읽는 실행기 오류를 발견했다. java.specification.version만 판정하도록 고치고 회귀 검사를 추가했으며 초기 실패 기록을 보존했다.
- 정릉 본문·ID·벡터·anchor는 기존 기준본과 대조했고 공개 승인 false를 유지했다. 개인 경로·불필요 검수 기록·평가 문항·정답·키는 선별 콘텐츠에서 제외했다.
- 실제 Gemini 공급자 상태·답변 품질을 새로 평가한 결과가 아니다. Windows/WSL2와 원섭 앱·음성·USB 기기는 아직 직접 검증하지 않았다.

# 원섭: GitHub에서 받아 정릉 RAG 연결하기

수요일 내부 연결용이다. 실행 코드와 정릉 자료·색인·경로 설정 도구를 저장소에서 함께 받는다. 원섭은 추가 자료 파일을 민섭에게 요청하지 않고 아래 순서로 시작할 수 있다. 서버용 Gemini 키는 Git이나 앱에 포함하지 않고 서버 환경으로 주입한다.

## 1. 앱 통합 기준과 서버 받기

2026-11-04 기준 로그인·해설·질문 통합은 [PR #21](https://github.com/Doggabimasil/doggabimasil-monorepo/pull/21)이 병합된 **front-develop**이다. main에는 아직 앱이 없어 `git pull origin main`만으로 통합 앱을 받을 수 없다. 앱 작업 폴더에서 미커밋 변경을 보존·정리한 뒤 다음 순서로 개인 작업 브랜치를 만든다.

```sh
git fetch origin
git switch front-develop
git pull --ff-only origin front-develop
git switch -c feature/front/voice-integration-wonseop
```

기존 작업 브랜치의 미반영 커밋은 삭제하지 않고 필요한 변경만 확인해 가져온다. `kr.doggabi.masil` 패키지·연주 앱의 Groovy Gradle 설정을 유지하며 별도 앱 프로젝트를 다시 만들지 않는다. Firebase 앱 설정은 `frontend/app/google-services.json`에 로컬 배치하고 커밋하지 않는다.

서버는 별도 clone의 최신 ai-develop을 받는다. 앱 폴더에서 AI 브랜치로 바꾸거나 서버를 받기 위해 앱 작업을 초기화하지 않는다. 이 실행 도구가 포함된 서버 브랜치와 앱 브랜치를 구분한다. 서버·AI 호출을 고치는 작업과 연주의 로그인 백 연결·원섭의 인물 음성 합성을 한 브랜치에서 동시에 변경하지 않는다.

## 2. 원섭 Windows 준비(WSL2)

앱은 기존 Windows Android Studio에서 계속 개발하고, 서버만 WSL2의 Ubuntu에서 실행한다. 서버 실행기(start_ai_handoff.py)는 Windows PowerShell/Python에서 직접 돌리지 않는다. Android 설정 주입은 아래 Windows 방법을 사용한다.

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

## 4. Android 앱에 실제 서버 설정 넣기

서버 프로세스를 계속 실행한 상태에서, 통합 앱의 **debug APK**를 설치한다. `adb reverse`만 열어서는 부족하며 서버가 만든 `app-development.json`도 앱 내부에 넣어야 한다. 설정이 없으면 앱에 **모의 응답 · 질문 서버 미연결**이 표시된다. 이는 API 코드가 없는 뜻이 아니라 현재 실행 설정이 없다는 뜻이다.

macOS/Linux에서 서버 저장소 루트의 별도 터미널로 실행한다. `adb`는 PATH 또는 `ANDROID_HOME`/`ANDROID_SDK_ROOT`에서 찾는다.

```sh
python3 backend/scripts/connect_android.py
```

이 명령은 서버 토큰 연결을 생성 호출 없이 검사하고, `kr.doggabi.masil`의 debug 권한 확인 → 포트 연결 → 앱 종료 → stdin으로 비공개 설정 주입 → 재실행 순서로 처리한다. 키·토큰을 명령 인자·공용 임시 파일·APK에 쓰지 않는다. 서버 키는 앱에 전달하지 않는다.

- 여러 기기는 `--device SERIAL`, adb 위치는 `--adb EXECUTABLE`로 지정한다.
- 별도 설정 파일은 `--config PATH`, PC 중계 포트는 `--host-port PORT`를 사용한다. 기기 쪽 URL/포트는 서버 설정을 그대로 유지한다.
- `run-as`가 실패하면 패키지 `kr.doggabi.masil`의 debug 앱인지 확인한다. release 앱의 보안을 풀어서 우회하지 않는다.
- 앱 업데이트는 설정을 보존할 수 있지만 앱 삭제·데이터 초기화·다른 패키지 설치 후에는 다시 연결한다. 점검이 끝났다는 이유로 설정 파일만 지워 실제 연결을 모의 응답으로 되돌리지 않는다.

Windows 앱과 WSL 서버를 사용하는 경우, **Windows PowerShell의 앱 저장소**에서 기존 주입 도구를 사용한다. ServerRepo에는 WSL 안의 서버 저장소 경로를 지정한다.

```powershell
powershell -ExecutionPolicy Bypass -File frontend/scripts/push-ai-dev-config.ps1 -ServerRepo '<WSL 안의 서버 저장소 경로>'
```

WSL의 서버 포트가 Windows localhost에 전달되지 않으면 PC의 loopback 중계 포트를 별도로 확인하고 `-HostPort`로 전달한다. 서버의 loopback 바인딩을 풀지 않는다. 새로운 Python 연결 도구도 Windows Python에서 접근 가능한 설정 파일·Windows adb·PC 중계 포트를 명시하면 사용할 수 있으나 Windows/WSL 직접 검증은 아직 미완료다.

실행 후 시작 화면 → 둘러보기 또는 로그인 → 정릉 해설 열기 → 질문을 연다. 연결 표시는 **내부 테스트 · 개발용 인증·합성 위치**여야 한다. 이 표시는 실제 모델을 쓴다는 뜻과 실제 Firebase/현장 검증 완료라는 뜻을 구분한다. 서버 응답이 늦으면 15초 안에 실패 안내로 끝내며 제한을 늘리거나 모의 응답으로 대체해 성공 처리하지 않는다.

[Android 로컬 서버 접근](https://developer.android.com/develop/ui/views/layout/webapps/access-local-server)·[네트워크 보안 설정](https://developer.android.com/privacy-and-security/security-config)을 참고한다.

## 5. 무엇이 실제이고 무엇이 개발용인가

| 구분 | 이번 내부 연결 | 운영 연결 때 교체/검증 |
|---|---|---|
| RAG | 정릉 37문서·27출처·768차원 색인과 설치형 엔진. 실제 Gemini 요청 | 자료/모델 변경 후 품질 확인 |
| 자료 수집·보강 | 민섭·예림. 본문/출처/ID/anchor를 유지한 선별 파생본 | 이용 조건·공개 범위·승인 |
| 인증 | loopback 전용 개발 토큰·합성 회원 | 연주 공통 Firebase 검증 |
| 장소/이야기 | content-info·manifest의 동일 ID를 런처·앱 설정에 그대로 사용. 정릉 수집 패키지는 JEONGNEUNG / JEONGNEUNG-01 | 실제 stories 관계·동일 버전·검수 콘텐츠 |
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

## 8. 통합 앱 실제 모델 연결 확인(2026-11-04)

macOS·Android 35 에뮬레이터의 통합 debug 앱과 이 Spring 서버·설치형 worker를 연결했다. 생성 모델·색인·프롬프트·Top 4·15초를 바꾸지 않았다.

| 경우 | 실제 관찰 |
|---|---|
| 신덕왕후 사망 시기 질문 | 실제 Gemini 답변·실록 출처 표시, 앱 receipt 후 COMPLETED/CHARGED. 전송부터 상태 관찰까지 약 6.1초인 단일 실행 |
| 정릉 주변 음식점 추천 | 실제 Gemini 근거 부족 결과를 글자로 표시, 출처/답변 음성 버튼 없음, receipt 후 COMPLETED/CHARGED. 지연값은 별도 신뢰 측정하지 않음 |
| 새 Android 연결 도구 | 기존 설정/서버 확인·앱 비공개 주입·재실행을 에뮬레이터에서 수행. 단위 검사 7개 통과 |

이 결과는 두 질문의 연결 확인이며 새 전체 품질 평가·p95·장기 가용성 보장이 아니다. 실제 로그인·익명 Firebase 검증과 현장 판정은 개발 토큰/합성 값이며, 답변 음성은 기존 기기 TTS다. 인물 목소리·말투 합성은 원섭의 후속 작업이다. 서버를 종료하면 앱도 실제 답변을 받을 수 없으므로 내부 점검 때 서버 실행 상태를 함께 확인한다.

## 도감 요약 저장 연결과 현재 이야기 ID

정릉 수집 패키지는 앱·도감과 같은 `JEONGNEUNG-01`을 사용한다. 런처는 이 값을 상수로 덮어쓰지 않고 `content-info.json`에서 읽어 worker·manifest·앱 설정·개인 상태 기록에 동일하게 적용한다. manifest의 버전·이야기 매핑·모든 청크의 장소/이야기가 다르면 시작하지 않는다. 같은 ID를 쓴다는 사실은 콘텐츠 공개 승인이나 실제 현장 인증을 뜻하지 않으며 승인값은 false를 유지한다.

내부 전용 DB에서 `JEONGNEUNG-01`은 첫 출시 도감에 보이는 `seq=1`이다. local 프로필이 이미 같은 장소·순서의 이야기를 넣었으면 제목·대본을 변경하지 않는다. 다른 장소/순서에 같은 ID가 있거나 해당 순서가 다른 ID로 사용 중이면 덮어쓰지 않고 실패한다. 기존 `integration-jeongneung-01` 전용 handoff 상태도 자동으로 이름을 바꾸지 않는다. 기존 프로세스를 종료하고 상태 폴더를 별도로 보관한 뒤 비어 있는 전용 상태로 다시 시작한다.

**이 런처의 개발 토큰은 회원 인증이 아니다.** `local,ai-demo` 질문 연결을 통과해도 회원 전용 요약·도감 저장 검증을 통과한 것은 아니다. 실제 회원 흐름은 팀 Firebase 설정과 등록·메일 인증을 마친 계정으로 별도 확인한다.

실제 회원 내부 검증의 조건은 다음과 같다.

1. 별도 테스트 DB 절대 경로 `DB_PATH`, 실제 서버 서비스 계정 경로 `FIREBASE_CREDENTIALS`, 안정적인 요청 HMAC, 동일 ID/버전의 콘텐츠 파일과 설치형 worker를 설정한다. 앱의 질문·요약·도감 요청도 같은 서버 주소를 사용한다.
2. `ai-demo` 없이 `ai-integration` 프로필, `--doggabi.ai.integration.enabled=true`, `--server.address=127.0.0.1`로 실행한다. `AI_PRESENCE_CONFIG`에 내부 검증에 사용할 장소별 관측점 JSON의 절대 경로를 반드시 지정한다. 설정 누락 시 시작을 거부하며, 예전 정릉 합성 좌표를 자동 사용하지 않는다. 이 프로필도 합성 위치를 사용하는 내부 검증이며 운영 위치 판정으로 보고하지 않는다.
3. 테스트 DB에 현재 콘텐츠와 같은 장소/이야기 행을 준비하고 실제 Firebase 회원 등록·메일 인증을 통과한다. UID를 임의로 바꾸거나 가짜 회원/공용 토큰으로 개인 API를 열지 않는다.
4. 실제 답변·receipt → 명시적 요약 선택 → 미리보기 → `WITH_SUMMARY` 저장 → 도감 재조회·출처를 확인한다. 처음 수집은 청취 80%, 이미 수집한 이야기는 현재 세션의 유효 답변으로 요약 추가·교체를 확인한다.
5. 교체 취소·같은 요청 재전송·신고 후 미리보기 무효·이야기만 저장을 확인하고 자동 테스트, 실제 API, 실제 앱 결과를 구분한다.

요약 저장·재전송·교체 확인은 서버에서 구현됐다. API 응답은 [COLLECTION_API.md](COLLECTION_API.md), 미리보기/신고/원자성 계약은 [AI_SUMMARY_REPORT_API.md](AI_SUMMARY_REPORT_API.md)를 따른다. 앱 연결 완료와 실제 회원 전체 경로 통과는 실행 증거를 별도로 확인한다.

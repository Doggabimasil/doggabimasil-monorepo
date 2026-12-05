# 도깨비마실

> 유적지에서 인물 해설을 듣고, 궁금한 이야기를 AI 이야기꾼에게 물어보고, 관람한 이야기를 도감에 모으는 Android 앱

## 목차

- [앱 설치와 시연](#앱-설치와-시연)
- [프로젝트 소개](#프로젝트-소개)
- [주요 기능](#주요-기능)
- [앱 화면](#앱-화면)
- [사용법](#사용법)
- [시스템 구조도](#시스템-구조도)
- [기술 스택](#기술-스택)
- [개발 환경에서 실행하기](#개발-환경에서-실행하기)
- [폴더 구조](#폴더-구조)
- [개발 팀 소개](#개발-팀-소개)
- [프로젝트 문서](#프로젝트-문서)

## 앱 설치와 시연

| 채널 | 배포 상태 |
| --- | --- |
| [원스토어에서 다운로드](https://m.onestore.co.kr/v2/ko-kr/app/0001012932) | 배포 완료 |
| Google Play | 심사 중 |

[도깨비마실 시연 영상](https://youtu.be/ZA66l2GsZFg)

## 프로젝트 소개

도깨비마실은 유적지를 찾아가는 과정부터 현장에서 해설을 듣고, 질문을 하고, 관람한 이야기를 다시 꺼내 보는 과정까지 하나의 앱으로 잇습니다. 정릉의 신덕왕후, 의릉의 경종, 심우장의 한용운처럼 장소와 관련된 인물을 중심으로 이야기를 구성합니다. 장소별 해설과 체험 가능 여부는 앱에서 확인할 수 있습니다.

## 주요 기능

| 기능 | 할 수 있는 일 |
| --- | --- |
| 유적지 지도 | 지도에서 장소를 찾고, 상세 화면에서 유적지와 관련 이야기를 살펴봅니다. |
| 인물 해설 | 현장 확인 후 선택한 장소의 해설을 듣습니다. |
| AI 이야기꾼 | 관람 중 생긴 질문을 하고, 검수 자료를 바탕으로 답변과 함께 제공되는 출처를 확인합니다. |
| 개인 도감 | 로그인 후 수집 조건을 충족한 이야기를 담고, 저장한 내용을 다시 확인합니다. |

## 앱 화면

| 유적지 지도 | 장소 상세 | 인물 해설 | AI 질문 | 개인 도감 |
| --- | --- | --- | --- | --- |
| <img src="docs/readme-assets/map.webp" width="160" alt="정릉·의릉·심우장이 표시된 유적지 지도"> | <img src="docs/readme-assets/heritage-detail.webp" width="160" alt="정릉 장소 상세와 기본 해설·골라 듣기 목록"> | <img src="docs/readme-assets/narration.webp" width="160" alt="신덕왕후 해설 재생 화면"> | <img src="docs/readme-assets/ai-question.webp" width="160" alt="신덕왕후 AI 질문 화면과 추천 질문"> | <img src="docs/readme-assets/collection.png" width="160" alt="정릉·의릉·심우장의 수집 현황이 보이는 도깨비 도감"> |

## 사용법

[도깨비마실 사용자 매뉴얼 PDF](docs/readme-assets/doggabimasil_manual_v1.0.pdf)에서 실제 화면을 보며 따라 할 수 있습니다. 매뉴얼은 **Android 앱 0.1.1의 정릉 체험**을 기준으로 작성했습니다. 앱 설치는 이 README 상단의 원스토어 링크를 이용하세요.

1. 앱을 실행하고 **로그인 없이 둘러보기**를 선택한 뒤, **지도**에서 **정릉**을 검색합니다.
2. 장소 상세에서 해설을 선택하고 **해설 시작하기**를 누릅니다. 위치 요청이 나오면 앱 사용 중 정확한 위치를 허용합니다.
3. 현장 확인이 완료되면 해설을 재생합니다. 궁금한 점은 글로 입력하거나 마이크 버튼을 길게 눌러 말하고, 답변에 출처가 표시되면 열어 확인합니다.
4. 정릉의 기본 해설과 골라 듣기를 합산해 **80% 이상** 들으면 **도감에 담기**를 선택할 수 있습니다. 로그인한 뒤 이야기만 저장하거나 대화 요약을 함께 남기고, **도감**에서 결과를 확인합니다.

## 시스템 구조도

<p align="center">
  <img src="docs/readme-assets/architecture.png" alt="Android 앱, AWS Lightsail의 Caddy·Spring Boot·Python RAG 워커와 SQLite, Firebase·네이버 지도·OpenAI의 연결을 보여주는 시스템 구조도" width="100%">
</p>

- **운영 서버** · Android 앱은 Duck DNS 주소로 HTTPS 요청을 보냅니다. AWS Lightsail에서 Caddy가 요청을 받고 같은 인스턴스의 Spring Boot로 전달합니다.
- **인증과 서비스 데이터** · 앱은 Firebase로 로그인하고 서버는 ID 토큰을 검증합니다. 회원·이야기·도감 데이터는 SQLite에 저장하고 Flyway로 스키마를 관리합니다.
- **AI 질문과 음성** · Spring Boot가 같은 서버의 Python 워커를 프로세스로 실행합니다. 워커는 읽기 전용 SQLite 색인에서 근거를 검색하고 설정된 모델 공급자를 호출합니다. 답변 음성은 서버의 음성 API가 별도로 처리합니다.

## 기술 스택

| 영역 | 기술 |
| --- | --- |
| Android | Java, XML, Gradle, Android SDK 36, minSdk 29(Android 10 이상) |
| 백엔드 | Java 17, Spring Boot, Gradle |
| 데이터 | SQLite, Flyway |
| AI | Python 3.11 이상, RAG 워커, SQLite 색인 |
| 인증·지도 | Firebase Authentication, 네이버 지도 SDK |

## 개발 환경에서 실행하기

### Android 앱

Android Studio에서 `frontend/`를 엽니다. SDK 36을 설치하고, Firebase 앱 설정 파일을 `frontend/app/google-services.json`에 둡니다. Google 로그인에 필요한 서명 지문 및 네이버 지도 설정은 모듈 문서를 참고합니다.

로컬 서버가 8080 포트에서 실행 중일 때, 에뮬레이터 연결과 디버그 APK 빌드는 `frontend/`에서 실행합니다.

```sh
adb reverse tcp:8080 tcp:8080
./gradlew :app:assembleDebug -PdoggabiApiBaseUrl=http://127.0.0.1:8080/
```

### 백엔드

JDK 17을 사용합니다. 실제 Firebase 인증을 사용하려면 `FIREBASE_CREDENTIALS`에 서비스 계정 파일 경로를 지정합니다. 설정을 마친 뒤 `backend/`에서 실행합니다.

```sh
./gradlew bootRun
```

Windows에서는 위 Gradle 명령의 `./gradlew`를 `gradlew.bat`로 바꿉니다. Firebase 설정 파일, 키, 서명 파일과 로컬 설정은 버전 관리에 포함하지 않습니다.

### AI 연결과 통합 검증

- [통합 실행·설정·DB 이력 안내](docs/guides/04-integration.md)에서 서버 설정, DB 마이그레이션 이력과 남은 공동 검증을 확인합니다.
- [앱 실행 안내](frontend/README.md)에서 Firebase, 지도 키, 서명, 개발 서버 연결 설정을 확인합니다.
- [AI 개발 연결 안내](ai/INTEGRATION.md)에서 Python 워커, 콘텐츠 묶음, 질문 API 연결 조건을 확인합니다.

실제 인증, 현장 통합, 답변 품질의 남은 검증 범위는 통합 안내를 따릅니다.

## 폴더 구조

```text
doggabimasil-monorepo/
├── frontend/  Android 앱
├── backend/   회원·음성·질문 등 서비스 API와 DB 마이그레이션
├── ai/        RAG 실행 코드와 앱·서버 연결 계약
└── docs/      프로젝트 요구사항, 상세 명세 및 통합 가이드
```

## 개발 팀 소개

국민대학교 모바일프로그래밍 2분반 01팀

| 이름 | 담당 |
| --- | --- |
| [이민섭](https://github.com/seopseopi) | 팀 리드, 앱 기획, AI·RAG, 인물 페르소나 |
| [신예림](https://github.com/yelim0522) | 유적지 지도, 위치·도착 판정 |
| [이원섭](https://github.com/Tonarion7) | 인물 해설, 음성 제작·검수 |
| [이지훈](https://github.com/hoon1002) | 도감 저장·획득, 앱 스토어 배포 |
| [황연주](https://github.com/jooya38) | 서버·DB, 인증, 스크럼 운영 |

## 프로젝트 문서

- [도깨비마실 PRD](docs/prd/00-root.md)
- [PRD 작성·읽기 가이드](docs/guides/01-prd.md)
- [상세 명세 가이드](docs/guides/02-spec.md)
- [바이브 코딩 가이드](docs/guides/03-vibe-coding.md)

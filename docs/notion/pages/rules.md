# 📌 RULES

<!-- notion-page-id: 4071e85ee44d8054aff3c2f0763ec93a -->

[노션 원문](https://app.notion.com/p/4071e85ee44d8054aff3c2f0763ec93a)

## 📝 회의 규칙

- 브랜치 전략
  1. <b>브랜치 구조</b>

  <callout icon="💡" color="gray_bg">
  master

  ├─ front-develop<br />│    └─ feature/\*<br />├─ back-develop<br />│    └─ feature/\*<br />├─ ai-develop<br />│    └─ feature/\*<br />└─ docs

  - 각 파트(front/back/ai)는 독립적으로 develop 브랜치를 사용한다.
  - 모든 작업은 해당 develop 브랜치에서 feature 브랜치를 생성하여 진행한다.
  - 작업 완료 후, feature 브랜치는 각 develop 브랜치로 merge한다.
  - 최종적으로 develop 브랜치들을 master로 merge하여 배포한다.
  </callout>

  <p />

  2. <b>브랜치 네이밍 형식 </b>

  <callout icon="💡" color="gray_bg">
  <b>\{type\}/\{part\}/\{feature\}-\{assignee\}</b>

  - type: feature, fix, refactor, docs, hotfix
    <table>
    <colgroup>
    <col width="141" />
    <col width="193.99537658691406" />
    </colgroup>
    <tr>
    <td>
    feature/
    </td>
    <td>
    일반 기능 개발
    </td>
    </tr>
    <tr>
    <td>
    fix/
    </td>
    <td>
    일반 버그 수정 (서비스는 돌아가는데 문제 있는 경우)
    </td>
    </tr>
    <tr>
    <td>
    refactor/
    </td>
    <td>
    기능 변화 없이 코드 구조 개선
    </td>
    </tr>
    <tr>
    <td>
    docs/
    </td>
    <td>
    문서 작업
    </td>
    </tr>
    <tr>
    <td>
    hotfix/
    </td>
    <td>
    긴급/치명적 버그 수정 (서비스 장애 수준→master 기준으로 바로 작업)
    </td>
    </tr>
    </table>
  - part: front, back, ai
  - feature: 기능명 (kebab-case)
  - assignee: 개발 담당 구별 시 사용(선택)
  </callout>

  <p />

  3. <b>브랜치 생성 및 병합 흐름</b>
     <p>
     1\. 각 develop 브랜치에서 feature 브랜치 생성
     </p>

     <p>
     2\. 기능 개발 진행
     </p>

     <p>
     3\. develop 브랜치로 PR 및 merge
     </p>

     <p>
     4\. 최종적으로 master 브랜치로 merge 후 배포
     </p>

     ```bash
     # front-develop 기준으로 브랜치 생성
     git checkout front-develop
     git checkout -b feature/front/login-jin

     # 작업 후
     git checkout front-develop
     git merge feature/front/login-jin

     # 백엔드/ai도 동일
     git checkout back-develop
     git checkout -b feature/back/crosswalk

     git checkout ai-develop
     git checkout -b feature/ai/model
     ```

  <p />

  4. <b>mast branch 머지 순서 규칙</b>
     <p>
     1\. back-develop 먼저 merge
     </p>

     <p>
     2\. ai-develop merge
     </p>

     <p>
     3\. front-develop 마지막 merge
     </p>

  <p>
  보통 front가 의존성이 가장 많으므로, API 기준으로 merge 진행
  </p>

  <p />
- 깃허브 커밋 규칙
  <p>
  <b>1. 커밋 유형 지정</b>
  </p>

  <table>
  <colgroup>
  <col width="214.33333333333334" />
  <col width="214.33333333333334" />
  </colgroup>
  <tr>
  <td>
  Prefix
  </td>
  <td>
  설명
  </td>
  </tr>
  <tr>
  <td>
  \[INIT\]
  </td>
  <td>
  개발 환경 초기 설정
  </td>
  </tr>
  <tr>
  <td>
  \[STYLE\]
  </td>
  <td>
  스타일 관련 기능(코드 포맷팅, 세미콜론 누락, 코드 자체의 변경이 없는 경우)
  </td>
  </tr>
  <tr>
  <td>
  \[DOCS\]
  </td>
  <td>
  문서 수정
  </td>
  </tr>
  <tr>
  <td>
  \[UPLOAD\]
  </td>
  <td>
  이미지 및 파일 단순 업로드
  </td>
  </tr>
  <tr>
  <td>
  \[FEAT\] 
  </td>
  <td>
  새로운 기능의 추가
  </td>
  </tr>
  <tr>
  <td>
  \[FIX\]
  </td>
  <td>
  버그 수정
  </td>
  </tr>
  <tr>
  <td>
  \[UPDATE\]
  </td>
  <td>
  기존 기능 보완
  </td>
  </tr>
  <tr>
  <td>
  \[REMOVE\]
  </td>
  <td>
  기능/요소/파일 등 삭제
  </td>
  </tr>
  <tr>
  <td>
  \[RENAME\]
  </td>
  <td>
  파일 또는 폴더 이름 변경
  </td>
  </tr>
  <tr>
  <td>
  \[MOVE\]
  </td>
  <td>
  코드 또는 파일 이동
  </td>
  </tr>
  <tr>
  <td>
  \[COMMENT\]
  </td>
  <td>
  주석 추가 또는 변경
  </td>
  </tr>
  <tr>
  <td>
  \[REFACTOR\]
  </td>
  <td>
  코드 리팩토링
  </td>
  </tr>
  <tr>
  <td>
  \[CHORE\]
  </td>
  <td>
  빌드 업무 수정, 패키지 매니저 수정(ex .gitignore 수정 같은 경우)
  </td>
  </tr>
  <tr>
  <td>
  \[TEST\]
  </td>
  <td>
  테스트 코트, 리펙토링 테스트 코드 추가
  </td>
  </tr>
  <tr>
  <td>
  \[REVERT\]
  </td>
  <td>
  이전 커밋 되돌리기
  </td>
  </tr>
  <tr>
  <td>
  \[BUILD\]
  </td>
  <td>
  빌드 시스템 수정
  </td>
  </tr>
  </table>

  2. 커밋 메시지 작성
     - 한국어 어떤 것에 대한 개발인지 명확하게 알 수 있도록 작성

<p />

<h2>
💬 소통 
</h2>

- 혹시 변경사항이나 수정사항 생기면 바로 바로 톡방에 공유
- 프로젝트 관련 공지 사항이 있을 시 가장 먼저 확인하는 팀원이 단체 톡방에 공유

<p />

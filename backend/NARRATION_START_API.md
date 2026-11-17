# 해설 시작 기록 API 제안

## 목적과 범위

로그인 회원이 앱에서 해설 재생을 실제 시작한 시각을 기록한다. 현장 방문을 인증하거나 이동 경로를 저장하지 않는다. 요청에는 위치·정확도·주소를 포함하지 않으며, 비회원 재생은 기록하지 않는다.

## `POST /api/v1/narration-starts`

인증된 Firebase 회원 토큰을 `Authorization: Bearer <ID token>`으로 보낸다. 이메일 가입자는 인증 완료 상태여야 한다. 삭제 대기 계정과 미등록 UID는 공통 `@CurrentMember` 인증 처리에서 거절한다.

요청 본문:

```json
{
  "eventId": "f88d31bf-9c45-4a44-8eb6-e7f6b17f7959",
  "siteId": "JEONGNEUNG",
  "storyId": "JEONGNEUNG-01"
}
```

`eventId`는 재전송 중복 방지용 UUID다. 해설 플레이어가 `PLAYING` 상태로 처음 전환될 때 앱이 만든다. 같은 이야기의 일시정지 후 재개는 새 시작으로 기록하지 않는다. 장소/이야기 전환 후 다시 재생하면 새 UUID를 쓴다. `startedAt`은 재생 시작 직후 서버가 수신해 DB에 쓴 UTC 시각이다.

정상 신규 기록은 `201 Created`, 같은 UID·`eventId`의 같은 입력 재전송은 기존 기록으로 `200 OK`를 반환한다. 같은 ID를 다른 장소/이야기에 재사용하면 `409 NARRATION_START_ID_REUSED`, 다른 장소에 속한 이야기나 없는 식별자는 `404`를 반환한다. 토큰 누락·미인증·미등록·삭제 대기 상태는 공통 인증 오류를 반환한다.

응답 예시:

```json
{
  "visitId": 1,
  "siteId": "JEONGNEUNG",
  "storyId": "JEONGNEUNG-01",
  "startedAt": "2026-11-18T03:00:00Z"
}
```

기록은 기존 `visits` 테이블에 저장한다. 기존 V1 스키마는 수정하지 않고 V12에서 `client_start_id`와 UID 단위 unique index를 추가한다. 서버 오류·연결 실패는 해설 재생을 막지 않고, 앱은 같은 UUID로 한 번 재전송한다. 실제 Firebase·서버 연결 결과와 격리 DB 복원 결과는 별도 실행 후 이 계약과 구분해 기록한다.

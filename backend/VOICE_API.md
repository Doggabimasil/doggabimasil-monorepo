# 인물 목소리 음성 API (정릉 · 의릉 · 심우장)

Java 17 / Spring Boot · 대상 back-develop. 기본 해설과 AI 답변을 **같은 인물 목소리**로 읽기 위한 API다. 공급자(기본 OpenAI TTS, 선택 Gemini TTS) 키는 서버 환경에만 두고 앱에 넣지 않는다. 앱은 연출된 합성 음성임을 화면에 안내한다(AUDIO03).

## 실행 설정

| 환경 변수 | 설명 |
|---|---|
| `VOICE_PROVIDER` | 기본 `openai-realtime`(OpenAI Realtime API로 낭독). `openai`(Speech API)는 2027-01-06 모델 종료 전까지 되돌림용, `gemini`는 무료 등급 하루 10회 한도라 시험용으로만 쓴다 |
| `OPENAI_API_KEY` 또는 `OPENAI_API_KEY_FILE` | OpenAI 사용 시 둘 중 **하나만** 설정. 파일은 저장소 밖 절대 경로. 없으면 서버는 뜨고 음성 API만 `503 VOICE_NOT_CONFIGURED` |
| `VOICE_OPENAI_REALTIME_MODEL` | 기본 `gpt-realtime-2.1-mini`(`openai-realtime`일 때) |
| `VOICE_OPENAI_MODEL` | 기본 `gpt-4o-mini-tts-2025-12-15`. `VOICE_PROVIDER=openai`일 때만 쓰며 2027-01-06에 종료된다 |
| `GEMINI_API_KEY` 또는 `GEMINI_API_KEY_FILE`, `VOICE_MODEL` | `VOICE_PROVIDER=gemini`일 때만. 모델 기본 `gemini-3.8-flash-tts` |
| `VOICE_JEONGNEUNG` | 신덕왕후 목소리. OpenAI 기본 `coral`(2026-11-11 샘플 비교로 확정). Gemini로 바꾸면 `Kore` |

말투 지시(`doggabi.voice.instructions.*`)는 OpenAI에만 낭독 문장과 분리해 보낸다(Realtime은 세션 instructions, Speech API는 `instructions` 필드). Gemini TTS는 지시를 소리 내어 읽으므로 보내지 않는다. OpenAI 스트리밍 WAV의 길이 헤더는 서버가 실제 길이로 고쳐 돌려준다.

키는 요청 헤더(OpenAI `Authorization`, Gemini `x-goog-api-key`)로만 보내고 URL·로그에 남기지 않는다. 리다이렉트는 따르지 않는다. 공급자 오류는 상태 코드만 기록하며 요청 문장·응답 본문은 로그에 남기지 않는다.

## 요청·응답

`POST /api/v1/voice/speech` · `Authorization: Bearer <Firebase ID token>` · `Content-Type: application/json`

```json
{ "siteId": "JEONGNEUNG", "text": "정릉은 조선 태조의 두 번째 왕비, 신덕왕후 강씨의 무덤입니다." }
```

성공: `200 audio/wav`(24kHz·16bit·모노) 바이트. 헤더 `X-Voice-Name`(목소리), `X-Voice-Cache`(HIT/MISS), `X-Voice-Synthetic: true`, `Cache-Control: no-store`.

- `openai-realtime`은 요청마다 Realtime WebSocket 세션을 하나 열어 문장을 읽게 한다(`reasoning.effort: minimal`, 24kHz PCM → WAV). 대화 모델이 문장을 바꿔 읽는 것을 막기 위해 오디오 자막을 원문과 비교하며, 공백·문장부호·대소문자 외의 차이가 있으면 `502 VOICE_PROVIDER_FAILED`로 돌려 앱의 기기 TTS·글자 대체 흐름을 따른다.
- 문장은 공백·줄바꿈을 한 칸으로 정리한 뒤 1~500자(코드 포인트)다. 앱은 **검수된 해설 문단이나 RAG의 정상·부분 답변 본문만** 보낸다. 근거 부족·거절·명확화는 음성으로 만들지 않는다(글자만).
- OpenAI는 낭독 문장을 바꾸지 않고 별도 `instructions`로 말투를 지정한다. Gemini 경로에는 말투 지시를 보내지 않고 지원하는 목소리 이름으로 인물을 고정한다.
- 정릉 신덕왕후는 `coral`, 의릉 경종은 `cedar`, 심우장 한용운은 `ash`로 설정한다. Realtime 목소리에는 `onyx`가 없어 심우장 즉석 답변은 `ash`이고, 미리 만든 심우장 해설·추천 답변 음원은 `onyx` 그대로다(통일 여부는 별도 결정). 각 장소의 말투 지시는 별도 `instructions` 필드에 전달한다. 실제 인물의 육성을 재현한 것이 아닌 합성 연출이다. 알려지지 않은 장소는 `404 VOICE_PERSONA_NOT_FOUND`.

## 비용·남용 방지

- Firebase 토큰 검증을 통과한 사용자만 호출한다. UID는 토큰에서만 얻는다.
- 사용자별 생성 시도 **분당 6회·일 60회(KST 0시 초기화)**. 같은 장소·목소리·문장은 메모리 캐시(64개)에서 다시 주며 캐시 재생은 한도를 쓰지 않는다.
- 한도·캐시는 프로세스 메모리에만 있어 재시작하면 비워진다. 다중 서버 배포 전에는 공유 저장소로 옮겨야 한다.
- 자동 재시도는 없다. 공급자 호출 상한은 20초로, 답변 첫 음성 20초 대체 정책과 맞춘다.

## 오류

공통 형식 `{code, message, retryable, retryAt}`.

| HTTP | code | 앱 처리 |
|---|---|---|
| 401 | AUTH_REQUIRED | 로그인·토큰 갱신 |
| 400 | VOICE_TEXT_INVALID | 보낼 문장 확인(빈 문장·500자 초과·제어 문자) |
| 404 | VOICE_PERSONA_NOT_FOUND | 해당 인물 목소리 미준비. 글자만 표시 |
| 429 | VOICE_RATE_LIMIT / VOICE_DAILY_LIMIT | `retryAt` 이후 재시도. 그동안 글자 유지 |
| 503 | VOICE_NOT_CONFIGURED | 서버 키 미설정. 글자만 표시 |
| 503 | VOICE_PROVIDER_BUSY | 공급자 혼잡, retryable=true |
| 504 | VOICE_TIMEOUT | 20초 초과, retryable=true. 정상 답변이 있고 현장 확인을 통과하면 기기 TTS로 대체 가능(AUDIO03) |
| 502 | VOICE_PROVIDER_FAILED | 공급자 거절·응답 이상, retryable=false |

## 남은 연결

- 앱의 답변 음성(`AnswerVoice`) API 연결과 정릉 coral 기본·주제 해설 교체를 반영했다. 실제 기기에서 재생·실패·20초 초과 시 대체 흐름의 검증은 남아 있다.
- AI 질문 API(ai-develop)와 통합할 때는 앱이 보낸 임의 문장 대신 서버가 보유한 답변(`answerId`)만 읽게 바꾸는 것을 검토한다. 그 전까지는 토큰·한도로만 남용을 막는다.
- 인물별 목소리 설정과 공급자 샘플 생성을 마쳤다. 전체 청취·발음 검수(신덕왕후·사을한 등)는 팀 확인이 필요하다.

의릉은 절제된 위엄과 온기를 담은 나직한 말투, 심우장은 담담하고 단단한 문인의 말투를 사용한다. `VOICE_UIREUNG`·`VOICE_SIMUJANG`으로 목소리를 재정의할 수 있다. Gemini 공급자를 명시적으로 사용할 때는 세 장소 모두 Gemini가 지원하는 목소리 이름으로 설정해야 한다.

정릉 해설 음원 변경으로 청취 번들도 갱신했다. 프론트 PR #98의 동일 버전과 함께 통합해야 하며, 이전 버전 청취 구간을 새 음원의 시간으로 변환하지 않는다.

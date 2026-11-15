#!/usr/bin/env python3
"""검수한 해설 대본(txt)을 서버 음성 API와 같은 OpenAI TTS 모델·coral 목소리로 WAV 음원으로 만든다.

키는 서버와 같은 방식(OPENAI_API_KEY 또는 저장소 밖 OPENAI_API_KEY_FILE)으로만 받고, 출력·명령 인자·파일에 남기지 않는다.
대본 문장은 바꾸지 않는다. 말투 지시는 input과 별도 instructions 필드로 보낸다. PCM을 WAV로 감싸 스트리밍 헤더 길이 문제를 피한다.

사용(WSL/Linux/macOS):
  python3 frontend/narration/make_narration_audio.py \
      --script frontend/narration/jeongneung_01.txt \
      --output frontend/app/src/main/assets/narration/jeongneung_01.wav
"""
import argparse
import json
import os
import sys
import wave

# 서버 backend/src/main/resources/application.yml의 doggabi.voice 기본값과 같게 유지한다.
DEFAULT_MODEL = "gpt-4o-mini-tts-2025-12-15"
DEFAULT_VOICE = "coral"  # 정릉 신덕왕후
DEFAULT_INSTRUCTIONS = "조선 초 왕비가 현대의 방문객에게 지난 일을 들려주듯, 차분하고 기품 있는 낮은 목소리로 천천히 또박또박 말한다. 감정을 과장하지 않는다."


def load_key():
    direct, path = os.environ.get("OPENAI_API_KEY"), os.environ.get("OPENAI_API_KEY_FILE")
    if bool(direct) == bool(path):
        sys.exit("OPENAI_API_KEY 또는 OPENAI_API_KEY_FILE 중 하나만 설정하세요.")
    if path:
        from pathlib import Path
        repo = Path(__file__).resolve().parents[2]
        if Path(path).resolve().is_relative_to(repo):
            sys.exit("키 파일은 저장소 밖에 보관하세요.")
        if not os.path.isabs(path) or not os.path.isfile(path):
            sys.exit("OPENAI_API_KEY_FILE은 저장소 밖 절대 경로의 파일이어야 합니다.")
        direct = open(path, encoding="utf-8").read().strip()
        if direct.startswith("OPENAI_API_KEY="):
            direct = direct.split("=", 1)[1]
    return direct.strip()


def synthesize(text, model, voice, key, instructions=DEFAULT_INSTRUCTIONS):
    import urllib.request
    import urllib.error
    body = {"model": model, "voice": voice, "input": text, "response_format": "pcm",
            "instructions": instructions}
    if len(text) > 4096:
        sys.exit("TTS 대본은 4096자 이하로 나누세요.")
    req = urllib.request.Request("https://api.openai.com/v1/audio/speech",
            data=json.dumps(body, ensure_ascii=False).encode(),
            headers={"Authorization": "Bearer " + key, "Content-Type": "application/json"})
    try:
        with urllib.request.urlopen(req, timeout=300) as response:
            pcm = response.read()
    except urllib.error.HTTPError as exc:
        sys.exit("TTS 실패: HTTP %s" % exc.code)
    if not pcm or len(pcm) % 2:
        sys.exit("TTS PCM 응답 형식 오류")
    return pcm, "audio/pcm;rate=24000"


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--script", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--model", default=DEFAULT_MODEL)
    parser.add_argument("--voice", default=DEFAULT_VOICE)
    parser.add_argument("--instructions-file", help="낭독문과 분리해 보낼 말투 지시 파일")
    parser.add_argument("--per-paragraph", action="store_true",
                        help="문단마다 따로 합성해 이어 붙인다(긴 대본이 약 2분에서 잘리는 문제 방지, 같은 목소리·지시 사용)")
    parser.add_argument("--gap-ms", type=int, default=700, help="--per-paragraph일 때 문단 사이 쉼")
    args = parser.parse_args()

    paragraphs = [p.strip() for p in open(args.script, encoding="utf-8").read().split("\n\n") if p.strip()]
    instructions = open(args.instructions_file, encoding="utf-8").read().strip() if args.instructions_file else DEFAULT_INSTRUCTIONS
    if args.per_paragraph:
        key, parts = load_key(), []
        gap = b"\0\0" * int(24000 * args.gap_ms / 1000)
        for i, p in enumerate(paragraphs):
            pcm, mime = synthesize(p, args.model, args.voice, key, instructions)
            parts.append(pcm if i == 0 else gap + pcm)
        audio = b"".join(parts)
    else:
        # 문단은 줄바꿈으로 이어 붙여 한 번에 읽힌다(문단 사이 쉼은 모델이 정한다).
        audio, mime = synthesize("\n\n".join(paragraphs), args.model, args.voice, load_key(), instructions)

    if audio[:4] == b"RIFF":
        with open(args.output, "wb") as f:
            f.write(audio)
    else:  # 원시 PCM(L16)
        rate = int(mime.split("rate=")[1].split(";")[0]) if "rate=" in mime else 24000
        with wave.open(args.output, "wb") as w:
            w.setnchannels(1)
            w.setsampwidth(2)
            w.setframerate(rate)
            w.writeframes(audio)
    with wave.open(args.output) as w:
        seconds = w.getnframes() / w.getframerate()
    print("model=%s voice=%s seconds=%.1f output=%s" % (args.model, args.voice, seconds, args.output))


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""검수한 해설 대본(txt)을 서버 음성 API와 같은 Gemini TTS 모델·인물 목소리로 WAV 음원으로 만든다.

키는 서버와 같은 방식(GEMINI_API_KEY 또는 저장소 밖 GEMINI_API_KEY_FILE)으로만 받고, 출력·명령 인자·파일에 남기지 않는다.
대본 문장은 바꾸지 않는다. 현재 TTS 모델은 말투 지시를 소리 내어 읽으므로 지시문을 붙이지 않는다.

사용(WSL/Linux/macOS):
  python3 frontend/narration/make_narration_audio.py \
      --script frontend/narration/jeongneung_01.txt \
      --output frontend/app/src/main/assets/narration/jeongneung_01.wav
"""
import argparse
import base64
import json
import os
import subprocess
import sys
import tempfile
import wave

# 서버 backend/src/main/resources/application.yml의 doggabi.voice 기본값과 같게 유지한다.
DEFAULT_MODEL = "gemini-3.8-flash-tts"
DEFAULT_VOICE = "Kore"  # 정릉 신덕왕후
ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/models/%s:generateContent"


def load_key():
    direct, path = os.environ.get("GEMINI_API_KEY"), os.environ.get("GEMINI_API_KEY_FILE")
    if bool(direct) == bool(path):
        sys.exit("GEMINI_API_KEY 또는 GEMINI_API_KEY_FILE 중 하나만 설정하세요.")
    if path:
        if not os.path.isabs(path) or not os.path.isfile(path):
            sys.exit("GEMINI_API_KEY_FILE은 저장소 밖 절대 경로의 파일이어야 합니다.")
        direct = open(path, encoding="utf-8").read().strip()
        if direct.startswith("GEMINI_API_KEY="):
            direct = direct.split("=", 1)[1]
    return direct.strip()


def synthesize(text, model, voice, key):
    body = {"contents": [{"parts": [{"text": text}]}],
            "generationConfig": {"responseModalities": ["AUDIO"],
                                 "speechConfig": {"voiceConfig": {"prebuiltVoiceConfig": {"voiceName": voice}}}}}
    # 키는 curl 설정 표준 입력으로만 넘겨 프로세스 목록에 보이지 않게 한다.
    config = 'header = "x-goog-api-key: %s"\nheader = "Content-Type: application/json"\nurl = "%s"\n' % (
        key, ENDPOINT % model)
    with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False, encoding="utf-8") as payload:
        json.dump(body, payload, ensure_ascii=False)
    try:
        out = subprocess.run(["curl", "--silent", "--max-time", "300", "--config", "-",
                              "--data-binary", "@" + payload.name, "--write-out", "\n%{http_code}"],
                             input=config, capture_output=True, text=True).stdout
    finally:
        os.remove(payload.name)
    response, _, status = out.rpartition("\n")
    data = json.loads(response or "{}")
    if status != "200":
        error = data.get("error", {})
        sys.exit("TTS 실패: HTTP %s %s %s" % (status, error.get("status", ""), error.get("message", "")[:160]))
    inline = data["candidates"][0]["content"]["parts"][0]["inlineData"]
    return base64.b64decode(inline["data"]), inline.get("mimeType", "")


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--script", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--model", default=DEFAULT_MODEL)
    parser.add_argument("--voice", default=DEFAULT_VOICE)
    args = parser.parse_args()

    # 문단은 줄바꿈으로 이어 붙여 한 번에 읽힌다(문단 사이 쉼은 모델이 정한다).
    paragraphs = [p.strip() for p in open(args.script, encoding="utf-8").read().split("\n\n") if p.strip()]
    audio, mime = synthesize("\n\n".join(paragraphs), args.model, args.voice, load_key())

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

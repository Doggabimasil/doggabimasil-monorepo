#!/usr/bin/env python3
"""추천 질문 검수 답변(assets/suggested/<storyId>.json)의 답변 음성을 만든다.

기본 해설·주제 해설과 같은 모델·목소리·말투 지시를 쓴다(화자 통일). 키는 make_narration_audio.py와 같은 방식
(OPENAI_API_KEY 또는 저장소 밖 OPENAI_API_KEY_FILE)으로만 받고 출력하지 않는다. 이미 있는 파일은 --force 없이는 다시 만들지 않는다
(같은 답변의 불필요한 재생성 방지). 결과는 process_voice.py와 같은 방식으로 앞뒤 무음 정리·음량 맞춤·16kHz 변환.

사용(WSL, 저장소 루트):
  python3 frontend/narration/suggested/make_suggested_audio.py frontend/app/src/main/assets/suggested/simwoojang-01.json \
      --voice onyx --instructions-file frontend/narration/voice/simujang.instructions.txt
"""
import argparse
import json
import os
import subprocess
import sys
import tempfile
import wave

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.dirname(HERE))
import make_narration_audio as tts  # noqa: E402


def main():
    p = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    p.add_argument("answers")
    p.add_argument("--voice", required=True)
    p.add_argument("--instructions-file", required=True)
    p.add_argument("--model", default=tts.DEFAULT_MODEL)
    p.add_argument("--force", action="store_true")
    a = p.parse_args()
    doc = json.load(open(a.answers, encoding="utf-8"))
    assets = os.path.dirname(os.path.dirname(os.path.abspath(a.answers)))
    instructions = open(a.instructions_file, encoding="utf-8").read().strip()
    key = None
    for item in doc["items"]:
        out = os.path.join(assets, item["audio"])
        if os.path.isfile(out) and not a.force:
            print("skip", item["id"])
            continue
        os.makedirs(os.path.dirname(out), exist_ok=True)
        key = key or tts.load_key()
        pcm, _ = tts.synthesize(item["text"], a.model, a.voice, key, instructions)
        with tempfile.TemporaryDirectory() as d:
            raw, script = os.path.join(d, "raw.wav"), os.path.join(d, "s.txt")
            with wave.open(raw, "wb") as w:
                w.setnchannels(1); w.setsampwidth(2); w.setframerate(24000); w.writeframes(pcm)
            open(script, "w", encoding="utf-8").write(item["text"])
            subprocess.run([sys.executable, os.path.join(os.path.dirname(HERE), "process_voice.py"),
                            "--input", raw, "--script", script, "--output", out,
                            "--map", os.path.join(d, "m.json")], check=True, stdout=subprocess.DEVNULL)
        with wave.open(out) as w:
            print("%-12s %.1fs" % (item["id"], w.getnframes() / w.getframerate()))


if __name__ == "__main__":
    main()

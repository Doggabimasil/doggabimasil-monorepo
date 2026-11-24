#!/usr/bin/env python3
"""앱에 담는 한국어 해설·배경음·추천 답 음성을 OGG(Opus)로 바꾸고, 자산 JSON의 경로를 함께 고친다.

영어·중국어 음원과 같은 형식(libopus, 모노)이다. 말소리 32kbps, 배경음 48kbps.
효과음(narration/sfx, 1.2MB)은 짧고 SoundPool로 겹쳐 울리므로 WAV로 둔다.

길이(durationMs)·말소리 구간·효과음 시점·문장 시각은 원래 WAV 기준값을 그대로 쓴다(Opus 인코더가 앞에 붙이는
여유분은 디코더가 지워 재생 시각이 같다). 한국어 음원을 다시 합성했으면(make_narration_audio.py·build_topic_catalog.py는
WAV를 만든다) 이 스크립트를 다시 돌린 뒤 build_listening_bundle.py --write와 build_sentence_sync.py --language ko를 돌린다.
이미 OGG인 것은 건너뛰므로 여러 번 돌려도 된다.

  python3 frontend/narration/encode_ogg_assets.py
"""
import json
import subprocess
from pathlib import Path

ASSETS = Path(__file__).resolve().parent.parent / "app/src/main/assets"
SPEECH = ["narration/*_01.wav", "narration/topics/*.wav", "suggested/*/*.wav", "i18n/*/suggested/*/*.wav"]
MUSIC = ["narration/bgm/*.wav"]


def encode(wav, bitrate):
    ogg = wav.with_suffix(".ogg")
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", str(wav), "-c:a", "libopus", "-b:a", bitrate,
                    "-ac", "1", str(ogg)], check=True)
    wav.unlink()
    return wav.relative_to(ASSETS).as_posix(), ogg.relative_to(ASSETS).as_posix()


def main():
    renamed = {}
    for patterns, bitrate in ((SPEECH, "32k"), (MUSIC, "48k")):
        for pattern in patterns:
            for wav in sorted(ASSETS.glob(pattern)):
                old, new = encode(wav, bitrate)
                renamed[old] = new
    # 이전 실행에서 바뀐 경로도 다시 고칠 수 있게, 지금 있는 OGG 이름으로도 표를 채운다.
    for patterns in (SPEECH, MUSIC):
        for pattern in patterns:
            for ogg in ASSETS.glob(pattern.replace(".wav", ".ogg")):
                new = ogg.relative_to(ASSETS).as_posix()
                renamed.setdefault(new[:-4] + ".wav", new)
    changed = 0
    for path in sorted(ASSETS.rglob("*.json")):
        text = path.read_text(encoding="utf-8")
        updated = text
        for old, new in renamed.items():
            updated = updated.replace('"' + old + '"', '"' + new + '"')
        if updated != text:
            json.loads(updated)  # 깨진 JSON을 쓰지 않는다
            path.write_text(updated, encoding="utf-8")
            changed += 1
    print(f"변환 {sum(1 for o, n in renamed.items() if not (ASSETS / o).exists())}개 경로, JSON {changed}개 수정")


if __name__ == "__main__":
    main()

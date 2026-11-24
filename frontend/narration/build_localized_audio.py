#!/usr/bin/env python3
"""번역한 해설 대본과 추천 답을 그 언어의 인물 목소리로 합성해 앱 자산(assets/i18n/<언어>/)에 넣는다.

한국어 해설을 만든 것과 같은 모델·목소리(정릉 coral, 의릉 cedar, 심우장 onyx)를 쓰고, 말투 지시만 그 언어로 준다
(voice/i18n/<언어>/<장소>.instructions.txt). 대본은 assets/i18n/<언어>/ 아래의 번역본을 그대로 읽는다.

만드는 것:
- 해설 21편: 문단마다 합성 → process_voice.py로 다듬기 → Opus(.ogg)로 압축해 assets/i18n/<언어>/narration/…
- 주제 목록 번역본(catalog.json)에 그 언어 음원의 경로·길이·말소리 구간·효과음 시점을 채움
- 기본 해설의 배경음 설정(*.ambience.json)과 도감 청취 구간 묶음(collection/*-listening-bundle.json).
  묶음은 서버(backend/src/main/resources/collection/i18n/<언어>/)에도 같은 내용으로 둔다.
- 추천 답 음성: assets/i18n/<언어>/suggested/<이야기>/<id>.ogg (한국어 추천 답과 같은 OGG/Opus)

키는 make_narration_audio.py와 같은 방식(OPENAI_API_KEY 또는 저장소 밖 OPENAI_API_KEY_FILE)으로만 받는다.
중간 파일(--work)은 저장소 밖에 둔다. 이미 만든 파일은 건너뛰므로 끊겨도 다시 실행하면 이어서 만든다.
대본·추천 답의 글이나 말투 지시가 바뀐 것은 다시 실행할 때 그 음원만 새로 만든다(글의 지문을 중간 파일 옆에 적어 둔다).

사용:
  OPENAI_API_KEY_FILE=/절대/경로/openai.env python3 frontend/narration/build_localized_audio.py --language en --work /tmp/doggabi-audio
"""
import argparse
import hashlib
import json
import os
import subprocess
import sys
import wave
from concurrent.futures import ThreadPoolExecutor

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "app", "src", "main", "assets")
SERVER_BUNDLES = os.path.join(HERE, "..", "..", "backend", "src", "main", "resources", "collection", "i18n")
sys.path.insert(0, HERE)
import build_topic_catalog as catalog_plan  # noqa: E402  효과음 계획과 문단 경계 규칙을 한국어와 같이 쓴다
import make_narration_audio as tts  # noqa: E402

VOICES = {"JEONGNEUNG": ("coral", "jeongneung"), "UIREUNG": ("cedar", "uireung"), "SIMWOOJANG": ("onyx", "simujang")}
STORIES = {"JEONGNEUNG": ("JEONGNEUNG-01", "narration/jeongneung_01.wav"), "UIREUNG": ("UIREUNG-01", "narration/uireung_01.wav"),
           "SIMWOOJANG": ("SIMWOOJANG-01", "narration/simwoojang_01.wav")}
GAP_MS, LEAD_MS = 700, 1000


def wav_seconds(path):
    with wave.open(path) as w:
        return w.getnframes() / w.getframerate()


def write_wav(path, pcm, rate=24000):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with wave.open(path, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(rate); w.writeframes(pcm)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--language", required=True, help="assets/i18n 아래의 언어 폴더 이름(en, zh-CN …)")
    parser.add_argument("--work", required=True, help="중간 파일을 둘 저장소 밖 폴더")
    parser.add_argument("--threads", type=int, default=6)
    args = parser.parse_args()
    lang, work = args.language, os.path.abspath(args.work)
    if os.path.commonpath([work, os.path.abspath(os.path.join(HERE, "..", ".."))]) == os.path.abspath(os.path.join(HERE, "..", "..")) \
            and "/local/" not in work + "/":
        sys.exit("--work는 저장소에 올라가지 않는 폴더로 지정하세요.")
    base = os.path.join(ASSETS, "i18n", lang)
    key = tts.load_key()
    instructions = {site: open(os.path.join(HERE, "voice", "i18n", lang, slug + ".instructions.txt"), encoding="utf-8").read().strip()
                    for site, (_, slug) in VOICES.items()}
    korean = json.load(open(os.path.join(ASSETS, "narration", "topics", "catalog.json"), encoding="utf-8"))["narrations"]
    overlay_path = os.path.join(base, "narration", "topics", "catalog.json")
    overlay = json.load(open(overlay_path, encoding="utf-8"))

    # (이름, 장소, 한국어 음원 경로, 대본 경로)
    tracks = [(os.path.basename(audio)[:-4], site, audio, audio[:-4] + ".txt") for site, (_, audio) in STORIES.items()]
    tracks += [(os.path.basename(n["scriptAsset"])[:-4], n["siteId"], n["scriptAsset"][:-4] + ".wav", n["scriptAsset"]) for n in korean]

    def speak(text, site):
        pcm, _ = tts.synthesize(text, tts.DEFAULT_MODEL, VOICES[site][0], key, instructions[site])
        return pcm

    def fresh(raw, text, site, stale):
        """글·목소리·말투 지시가 그대로면 True. 바뀌었으면 예전에 만든 파일(stale)을 지워 다시 만들게 한다."""
        stamp = hashlib.sha256("\0".join((text, tts.DEFAULT_MODEL, VOICES[site][0], instructions[site])).encode()).hexdigest()
        path = raw + ".sha256"
        known = open(path).read().strip() if os.path.isfile(path) else None
        # 지문을 적기 전에 만든 중간 파일은 지금 글로 만든 것으로 본다.
        same = known == stamp or (known is None and os.path.isfile(raw))
        if not same:
            for old in (raw,) + tuple(stale):
                if os.path.isfile(old):
                    os.remove(old)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        open(path, "w").write(stamp + "\n")
        return same

    def narration(track):
        name, site, audio, script = track
        raw, processed, voice_map = (os.path.join(work, lang, kind, name + ext) for kind, ext in (("raw", ".wav"), ("processed", ".wav"), ("maps", ".json")))
        out = os.path.join(base, audio[:-4] + ".ogg")
        script_path = os.path.join(base, script)
        paragraphs = [p.strip() for p in open(script_path, encoding="utf-8").read().split("\n\n") if p.strip()]
        if not fresh(raw, "\n\n".join(paragraphs), site, (processed, voice_map, out)):
            changed.append(name)
        if not os.path.isfile(raw):
            gap = b"\0\0" * int(24000 * GAP_MS / 1000)
            write_wav(raw, gap.join(speak(p, site) for p in paragraphs))
        if not os.path.isfile(voice_map):
            for folder in (processed, voice_map):
                os.makedirs(os.path.dirname(folder), exist_ok=True)
            subprocess.run([sys.executable, os.path.join(HERE, "process_voice.py"), "--input", raw, "--script", script_path,
                            "--output", processed, "--map", voice_map, "--lead-ms", str(LEAD_MS)], check=True, capture_output=True)
        if not os.path.isfile(out):
            os.makedirs(os.path.dirname(out), exist_ok=True)
            subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", processed, "-c:a", "libopus", "-b:a", "32k", "-ac", "1", out], check=True)
        return name, json.load(open(voice_map, encoding="utf-8")), out

    changed = []
    with ThreadPoolExecutor(args.threads) as pool:
        maps = {name: (m, out) for name, m, out in pool.map(narration, tracks)}

    # 주제 목록: 그 언어 음원의 경로·길이·말소리 구간·효과음 시점
    plans = {name: sfx for group in (catalog_plan.TOPICS, catalog_plan.SIMWOOJANG_TOPICS, catalog_plan.UIREUNG_TOPICS)
             for _, name, _, _, _, _, sfx, _ in group}
    for n in korean:
        name = os.path.basename(n["scriptAsset"])[:-4]
        m, _ = maps[name]
        overlay["narrations"].setdefault(n["narrationId"], {}).update({
            "audioAsset": "i18n/%s/%s.ogg" % (lang, n["scriptAsset"][:-4]), "durationMs": m["durationMs"],
            "sfxCues": catalog_plan.cues_for(plans[name], m["paragraphBreaks"]), "speech": m["speech"]})
    with open(overlay_path, "w", encoding="utf-8") as f:
        f.write(json.dumps(overlay, ensure_ascii=False, indent=1) + "\n")
    # 기본 해설의 배경음 설정
    for audio, map_name, bgm, sfx_plan in catalog_plan.BASIC:
        m, _ = maps[map_name]
        with open(os.path.join(base, audio[:-4] + ".ambience.json"), "w", encoding="utf-8") as f:
            json.dump({"bgmAsset": "narration/bgm/%s.ogg" % bgm, "durationMs": m["durationMs"],
                       "sfxCues": catalog_plan.cues_for(sfx_plan, m["paragraphBreaks"]), "speech": m["speech"]}, f, separators=(",", ":"))
    # 도감 청취 구간 묶음: 기본 해설 + 주제 6편을 한 줄로 이은 길이
    for site, (story, audio) in STORIES.items():
        names = [(story, os.path.basename(audio)[:-4], audio)] + [
            (n["narrationId"], os.path.basename(n["scriptAsset"])[:-4], n["scriptAsset"][:-4] + ".wav")
            for n in sorted((n for n in korean if n["siteId"] == site), key=lambda n: n["displayOrder"])]
        offset, rows, digest = 0, [], hashlib.sha256()
        for track_id, name, path in names:
            m, out = maps[name]
            sha = hashlib.sha256(open(out, "rb").read()).hexdigest()
            digest.update((track_id + sha + str(m["durationMs"])).encode())
            rows.append({"trackId": track_id, "audioAsset": "i18n/%s/%s.ogg" % (lang, path[:-4]), "durationMs": m["durationMs"],
                         "offsetMs": offset, "audioSha256": sha})
            offset += m["durationMs"]
        bundle = {"storyId": story, "version": "%s-listening-%s-%s" % (site.lower(), lang, digest.hexdigest()[:16]),
                  "totalDurationMs": offset, "tracks": rows}
        # 서버도 같은 묶음의 전체 길이로 도감 저장을 검사하므로, 한국어 묶음처럼 앱과 서버에 같은 내용을 둔다.
        for path in (os.path.join(base, "collection", site.lower() + "-listening-bundle.json"),
                     os.path.join(SERVER_BUNDLES, lang, site.lower() + "-listening-bundle.json")):
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "w", encoding="utf-8") as f:
                json.dump(bundle, f, ensure_ascii=False, indent=1)

    # 추천 답 음성
    def suggested(job):
        story, item_id, text, site = job
        raw = os.path.join(work, lang, "suggested-raw", story, item_id + ".wav")
        out = os.path.join(base, "suggested", story, item_id + ".ogg")
        processed = os.path.join(work, lang, "suggested-processed", story, item_id + ".wav")
        if not fresh(raw, text, site, (out,)):
            changed.append(story + "/" + item_id)
        if not os.path.isfile(raw):
            write_wav(raw, speak(text, site))
        if not os.path.isfile(out):
            os.makedirs(os.path.dirname(out), exist_ok=True)
            os.makedirs(os.path.dirname(processed), exist_ok=True)
            script = raw[:-4] + ".txt"
            open(script, "w", encoding="utf-8").write(text + "\n")
            subprocess.run([sys.executable, os.path.join(HERE, "process_voice.py"), "--input", raw, "--script", script,
                            "--output", processed, "--map", raw[:-4] + ".json"], check=True, capture_output=True)
            subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", processed, "-c:a", "libopus", "-b:a", "32k", "-ac", "1", out], check=True)
        return wav_seconds(processed) if os.path.isfile(processed) else 0

    jobs = []
    for site, (story, _) in STORIES.items():
        path = os.path.join(base, "suggested", story.lower() + ".json")
        for item_id, item in json.load(open(path, encoding="utf-8"))["items"].items():
            jobs.append((story.lower(), item_id, item["text"], site))
    with ThreadPoolExecutor(args.threads) as pool:
        seconds = list(pool.map(suggested, jobs))
    total = sum(m["durationMs"] for m, _ in maps.values()) / 60000
    size = sum(os.path.getsize(out) for _, out in maps.values()) / 1048576
    print("%s: 해설 %d편 %.1f분 %.1fMB, 추천 답 %d개 %.0f초" % (lang, len(maps), total, size, len(seconds), sum(seconds)))
    print("새로 만든 음원: " + (", ".join(sorted(changed)) if changed else "없음(글이 바뀌지 않음)"))


if __name__ == "__main__":
    main()

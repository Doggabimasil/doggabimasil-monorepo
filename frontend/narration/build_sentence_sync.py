#!/usr/bin/env python3
"""해설 음원마다 문장 시작 시각(<음원>.sentences.json)을 만든다. 앱은 이 시각으로 지금 읽는 문장을 밝힌다.

노래 가사 싱크(LRC)와 같은 방식이다. 음원을 음성 인식(whisper-1, 단어별 시각)에 한 번 넣고, 인식한 글자를
대본 글자와 줄 맞춤(difflib)해 문장 첫 글자의 시각을 구한다. 인식이 대본과 조금 달라도(띄어쓰기·숫자·오인식)
맞는 글자가 이어지는 곳의 시각을 쓰고, 못 맞춘 문장은 앞뒤 문장 사이에서 글자 수 비율로 채운다.

문장 나누기는 앱의 TranscriptSync.sentences와 같아야 한다(문장 수가 다르면 앱은 이 파일을 쓰지 않는다).
결과 파일에는 음원 해시를 적어, 음원이 바뀌지 않았으면 다시 만들지 않는다(--force로 다시).

키는 make_narration_audio.py와 같은 방식(OPENAI_API_KEY 또는 저장소 밖 OPENAI_API_KEY_FILE)으로만 받는다.
  OPENAI_API_KEY_FILE=/절대/경로/openai.env python3 frontend/narration/build_sentence_sync.py --language ko
"""
import argparse
import difflib
import hashlib
import json
import os
import sys
import unicodedata
import urllib.request
import uuid
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))
from make_narration_audio import load_key  # noqa: E402

HERE = Path(__file__).resolve().parent
ASSETS = HERE.parent / "app/src/main/assets"
ENDS = ".?!。？！…"
CLOSERS = "\"'”’」』)）]"
WHISPER_LANGUAGE = {"ko": "ko", "en": "en", "zh-CN": "zh"}


def sentences(text):
    """앱의 TranscriptSync.sentences와 같은 규칙. [(시작, 끝)] 글자 위치."""
    out, start, i, n = [], 0, 0, len(text)

    def add(a, b):
        while a < b and text[a].isspace():
            a += 1
        while b > a and text[b - 1].isspace():
            b -= 1
        if b > a:
            out.append((a, b))

    while i < n:
        ch = text[i]
        if ch == "\n":
            add(start, i)
            start = i + 1
        elif ch in ENDS:
            j = i + 1
            while j < n and (text[j] in ENDS or text[j] in CLOSERS):
                j += 1
            if j >= n or text[j].isspace() or ch in "。？！":
                add(start, j)
                start = j
                i = j
                continue
        i += 1
    add(start, n)
    return out


def norm(ch):
    ch = unicodedata.normalize("NFKC", ch).lower()
    return ch if ch.isalnum() else ""


def tracks(language):
    """(음원, 대본) 쌍. 기본 해설 3편과 주제별 해설."""
    if language == "ko":
        for audio in sorted((ASSETS / "narration").glob("*_01.ogg")):
            yield audio, HERE / (audio.stem + ".txt")
        for audio in sorted((ASSETS / "narration/topics").glob("*.ogg")):
            yield audio, audio.with_suffix(".txt")
    else:
        root = ASSETS / "i18n" / language / "narration"
        for audio in sorted(root.glob("*_01.ogg")) + sorted((root / "topics").glob("*.ogg")):
            yield audio, audio.with_suffix(".txt")


def transcribe(audio, language, prompt, key):
    boundary = uuid.uuid4().hex
    fields = [("model", "whisper-1"), ("response_format", "verbose_json"), ("timestamp_granularities[]", "word"),
              ("language", WHISPER_LANGUAGE[language]), ("prompt", prompt)]
    body = b""
    for name, value in fields:
        body += f"--{boundary}\r\nContent-Disposition: form-data; name=\"{name}\"\r\n\r\n{value}\r\n".encode()
    mime = "audio/wav" if audio.suffix == ".wav" else "audio/ogg"
    body += (f"--{boundary}\r\nContent-Disposition: form-data; name=\"file\"; filename=\"{audio.name}\"\r\n"
             f"Content-Type: {mime}\r\n\r\n").encode() + audio.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    request = urllib.request.Request("https://api.openai.com/v1/audio/transcriptions", data=body, headers={
        "Authorization": "Bearer " + key, "Content-Type": "multipart/form-data; boundary=" + boundary})
    with urllib.request.urlopen(request, timeout=300) as response:
        return json.load(response)


def starts_for(text, words):
    """대본 문장마다 시작 시각(ms)과, 인식 글자와 맞춘 문장 수."""
    ranges = sentences(text)
    script, owner = [], []
    for index, (a, b) in enumerate(ranges):
        for k in range(a, b):
            c = norm(text[k])
            if c:
                script.append(c)
                owner.append(index)
    heard, times = [], []
    for word in words:
        chars = [norm(c) for c in word["word"]]
        chars = [c for c in chars if c]
        for k, c in enumerate(chars):
            heard.append(c)
            times.append(word["start"] + (word["end"] - word["start"]) * k / max(1, len(chars)))
    at = [None] * len(script)
    matcher = difflib.SequenceMatcher(None, script, heard, autojunk=False)
    for block in matcher.get_matching_blocks():
        if block.size < 2:  # 한 글자만 우연히 같은 곳은 믿지 않는다
            continue
        for k in range(block.size):
            at[block.a + k] = times[block.b + k]
    found = [None] * len(ranges)
    first = {}
    for k, index in enumerate(owner):
        first.setdefault(index, k)
    for index in range(len(ranges)):
        k0 = first.get(index)
        if k0 is None:
            continue
        # 문장 앞쪽 몇 글자 안에서 맞춘 첫 글자, 거기서 첫 글자까지 되돌린 시각
        for k in range(k0, min(len(script), k0 + 12)):
            if owner[k] != index:
                break
            if at[k] is not None:
                found[index] = at[k]
                break
    matched = sum(1 for t in found if t is not None)
    # 못 맞춘 문장은 앞뒤 맞춘 문장 사이에서 글자 수 비율로 채운다.
    length = [max(1, sum(1 for k in range(a, b) if norm(text[k]))) for a, b in ranges]
    total_end = words[-1]["end"] if words else 0.0
    i = 0
    while i < len(found):
        if found[i] is not None:
            i += 1
            continue
        j = i
        while j < len(found) and found[j] is None:
            j += 1
        left = found[i - 1] if i > 0 else (words[0]["start"] if words else 0.0)
        left_len = length[i - 1] if i > 0 else 0
        right = found[j] if j < len(found) else total_end
        span = sum(length[i:j]) + left_len
        t = left + (right - left) * left_len / max(1, span) if i > 0 else left
        for k in range(i, j):
            found[k] = t
            t += (right - left) * length[k] / max(1, span)
        i = j
    out, last = [], 0
    for t in found:
        ms = max(last, int(round(t * 1000)))
        out.append(ms)
        last = ms
    return out, matched, len(ranges)


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--language", required=True, choices=sorted(WHISPER_LANGUAGE))
    parser.add_argument("--only", help="이 이름이 들어간 음원만")
    parser.add_argument("--force", action="store_true")
    parser.add_argument("--keep", help="인식 결과(json)를 남길 폴더(검수용, 저장소 밖)")
    args = parser.parse_args()
    key = None
    for audio, script in tracks(args.language):
        if args.only and args.only not in audio.name:
            continue
        if not script.is_file():
            print("대본 없음:", script)
            continue
        out = audio.with_suffix(".sentences.json")
        digest = hashlib.sha256(audio.read_bytes()).hexdigest()
        text = script.read_text(encoding="utf-8").replace("\r\n", "\n").strip()
        if out.is_file() and not args.force:
            old = json.loads(out.read_text(encoding="utf-8"))
            if old.get("audioSha256") == digest and old.get("sentences") == len(sentences(text)):
                print("그대로:", out.name)
                continue
        key = key or load_key()
        result = transcribe(audio, args.language, text[:400], key)
        starts, matched, count = starts_for(text, result.get("words") or [])
        if matched < count:
            # 대본 앞부분을 힌트로 주면 드물게 첫 구간을 엉뚱하게 받아 적는다. 힌트 없이 한 번 더 듣고 더 많이 맞은 쪽을 쓴다.
            retry = transcribe(audio, args.language, "", key)
            again = starts_for(text, retry.get("words") or [])
            if again[1] > matched:
                result, (starts, matched, count) = retry, again
        if args.keep:
            Path(args.keep).mkdir(parents=True, exist_ok=True)
            (Path(args.keep) / (audio.name + ".json")).write_text(json.dumps(result, ensure_ascii=False), encoding="utf-8")
        out.write_text(json.dumps({"version": 1, "audioSha256": digest, "sentences": count, "startsMs": starts},
                                  separators=(",", ":")) + "\n", encoding="utf-8")
        print(f"{out.relative_to(ASSETS)}: 문장 {count}개 중 {matched}개를 인식 글자와 맞춤")


if __name__ == "__main__":
    main()

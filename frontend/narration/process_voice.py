#!/usr/bin/env python3
"""TTS로 만든 해설 WAV를 앱에 넣기 좋게 다듬는다(외부 라이브러리 없이 표준 라이브러리만 사용).

- 앞뒤 무음 제거(말 앞뒤로 짧은 여유는 남김). --lead-ms로 배경음이 먼저 들어올 앞 여백을 일정하게 둘 수 있음
- 말소리 구간 기준 음량 맞춤(목표 RMS)과 피크 제한 → 주제마다 음량이 비슷하게 들림
- 16 kHz 모노로 변환(앱 용량 절약)
- 말소리 구간 지도(speech map)와 문단 사이 쉼 위치를 JSON으로 출력 → 앱이 배경음 더킹과 효과음 시점에 사용

사용:
  python3 frontend/narration/process_voice.py --input raw.wav --script topic.txt \
      --output app/src/main/assets/narration/topics/x.wav --map x.map.json
"""
import argparse
import array
import json
import math
import wave

FRAME_MS = 20
TARGET_RMS_DBFS = -20.0
PEAK_LIMIT = 0.89  # 약 -1 dBFS
OUT_RATE = 16000
PAD_MS = 180


def read_mono(path):
    with wave.open(path) as w:
        assert w.getsampwidth() == 2, "16-bit PCM만 지원"
        rate, ch = w.getframerate(), w.getnchannels()
        data = array.array("h", w.readframes(w.getnframes()))
    if ch > 1:
        data = array.array("h", (sum(data[i:i + ch]) // ch for i in range(0, len(data), ch)))
    return [s / 32768.0 for s in data], rate


def frame_rms(samples, rate):
    n = int(rate * FRAME_MS / 1000)
    out = []
    for i in range(0, len(samples) - n + 1, n):
        seg = samples[i:i + n]
        out.append(math.sqrt(sum(x * x for x in seg) / n))
    return out, n


def speech_frames(rms):
    loud = sorted(rms)[int(len(rms) * 0.9)] if rms else 0
    threshold = max(loud * 0.06, 10 ** (-50 / 20))
    return [r > threshold for r in rms]


def segments(flags, merge_gap_frames, min_frames):
    segs, start = [], None
    for i, f in enumerate(flags + [False]):
        if f and start is None:
            start = i
        elif not f and start is not None:
            segs.append([start, i])
            start = None
    merged = []
    for s in segs:
        if merged and s[0] - merged[-1][1] <= merge_gap_frames:
            merged[-1][1] = s[1]
        else:
            merged.append(s)
    return [s for s in merged if s[1] - s[0] >= min_frames]


def resample(samples, src, dst):
    if src == dst:
        return samples
    ratio = src / dst
    cutoff = min(1.0, dst / src) * 0.92
    half = 12
    taps = range(-half + 1, half + 1)
    n_out = int(len(samples) / ratio)
    out = [0.0] * n_out
    for n in range(n_out):
        t = n * ratio
        base = int(t)
        frac = t - base
        acc = 0.0
        for k in taps:
            idx = base + k
            if 0 <= idx < len(samples):
                x = k - frac
                sinc = cutoff if x == 0 else math.sin(math.pi * cutoff * x) / (math.pi * x)
                win = 0.5 + 0.5 * math.cos(math.pi * x / half)
                acc += samples[idx] * sinc * win
        out[n] = acc
    return out


def main():
    p = argparse.ArgumentParser()
    p.add_argument("--input", required=True)
    p.add_argument("--script", required=True)
    p.add_argument("--output", required=True)
    p.add_argument("--map", required=True)
    p.add_argument("--lead-ms", type=int, default=0, help="앞에 둘 무음(ms). 배경음 페이드 인·시작 효과음 자리")
    a = p.parse_args()

    samples, rate = read_mono(a.input)
    rms, n = frame_rms(samples, rate)
    flags = speech_frames(rms)
    first = flags.index(True)
    last = len(flags) - 1 - flags[::-1].index(True)
    pad = int(PAD_MS / FRAME_MS)
    lo, hi = max(0, first - pad) * n, min(len(samples), (last + 1 + pad) * n)
    samples = samples[lo:hi]

    # 말소리 구간 RMS 기준 음량 맞춤
    rms, n = frame_rms(samples, rate)
    flags = speech_frames(rms)
    speech = [r for r, f in zip(rms, flags) if f]
    level = math.sqrt(sum(r * r for r in speech) / len(speech))
    gain = 10 ** (TARGET_RMS_DBFS / 20) / level
    peak = max(abs(x) for x in samples) * gain
    if peak > PEAK_LIMIT:  # 드문 순간 피크는 부드럽게 눌러 줌
        knee = PEAK_LIMIT * 0.8
        def limit(v):
            s = abs(v)
            if s <= knee:
                return v
            soft = knee + (PEAK_LIMIT - knee) * math.tanh((s - knee) / (PEAK_LIMIT - knee))
            return math.copysign(soft, v)
        samples = [limit(x * gain) for x in samples]
    else:
        samples = [x * gain for x in samples]

    # 앞뒤 10 ms 페이드로 잡음 방지
    fade = int(rate * 0.01)
    for i in range(fade):
        samples[i] *= i / fade
        samples[-1 - i] *= i / fade

    out = resample(samples, rate, OUT_RATE)
    lead = max(0, int(OUT_RATE * (a.lead_ms - PAD_MS) / 1000)) if a.lead_ms else 0
    out = [0.0] * lead + out
    pcm = array.array("h", (max(-32767, min(32767, int(round(x * 32767)))) for x in out))
    with wave.open(a.output, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(OUT_RATE)
        w.writeframes(pcm.tobytes())

    # 말소리 지도: 250 ms 이하 틈은 이어 붙임
    rms, n = frame_rms(out, OUT_RATE)
    flags = speech_frames(rms)
    segs = segments(flags, merge_gap_frames=12, min_frames=3)
    ms = lambda f: f * FRAME_MS
    speech_ms = [[ms(s), ms(e)] for s, e in segs]
    gaps = [(speech_ms[i + 1][0] - speech_ms[i][1], speech_ms[i][1], speech_ms[i + 1][0])
            for i in range(len(speech_ms) - 1)]
    paragraphs = [x for x in open(a.script, encoding="utf-8").read().split("\n\n") if x.strip()]
    duration_ms = int(len(out) * 1000 / OUT_RATE)
    # 문단 경계: 글자 수 비율로 예상한 시점 근처(±7초)에서 가장 긴 쉼을 고른다.
    lengths = [len(x.strip()) for x in paragraphs]
    total, acc, breaks_ms = sum(lengths), 0, []
    for length in lengths[:-1]:
        acc += length
        expected = duration_ms * acc / total
        near = [g for g in gaps if abs((g[1] + g[2]) / 2 - expected) <= 7000
                and not any(g[1] == b[0] for b in breaks_ms)]
        if near:
            g = max(near, key=lambda g: g[0] - abs((g[1] + g[2]) / 2 - expected) * 0.05)
            breaks_ms.append([g[1], g[2]])
    breaks_ms.sort()
    json.dump({"durationMs": duration_ms, "speech": speech_ms, "paragraphBreaks": breaks_ms},
              open(a.map, "w", encoding="utf-8"))
    print("%s: %.1fs (trim %.1fs) gain %+.1fdB peak %.2f segs %d breaks %s" % (
        a.output.rsplit("/", 1)[-1], duration_ms / 1000, (len(read_mono(a.input)[0]) / rate) - duration_ms / 1000,
        20 * math.log10(gain), min(peak, PEAK_LIMIT), len(speech_ms),
        [round(b[0] / 1000, 1) for b in breaks_ms]))


if __name__ == "__main__":
    main()

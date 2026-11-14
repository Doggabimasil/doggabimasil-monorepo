#!/usr/bin/env python3
"""정릉 주제별 해설에 쓰는 배경음악(BGM)과 연출 효과음(SFX)을 코드로 직접 합성한다.

- 외부 음원·샘플을 쓰지 않는다. 모든 소리는 아래 수식(사인파, 카플러스-스트롱 현 모델, 필터링한 잡음)으로 만든다.
  → 저작권: 팀 자체 제작 음원.
- 효과음은 분위기 연출용이며, 당시의 실제 소리나 녹음을 흉내 내거나 그렇게 소개하지 않는다.
- BGM은 이음매 없이 반복되도록 루프 길이 안에서 끝나지 않은 꼬리를 앞쪽에 겹쳐 넣는다.

사용: python3 frontend/narration/synth_sound.py  (assets/narration/bgm, sfx 에 WAV 생성)
"""
import array
import math
import os
import random
import wave

RATE = 22050
LOOP_S = 24.0
HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.join(HERE, "..", "app", "src", "main", "assets", "narration")

# 한국 전통 평조 느낌의 5음(궁·상·각·치·우에 대응하는 C D F G A 계열)
def hz(semitones_from_a4):
    return 440.0 * 2 ** (semitones_from_a4 / 12)

PENTA = [-9, -7, -4, -2, 0]  # C4 D4 F4 G4 A4 (A4 기준 반음 거리)


def note(octave_shift, degree):
    return hz(PENTA[degree % 5] + 12 * (octave_shift + degree // 5))


def buf(seconds):
    return [0.0] * int(seconds * RATE)


def add_loop(dst, src, start):
    n = len(dst)
    for i, v in enumerate(src):
        dst[(start + i) % n] += v


def add_once(dst, src, start):
    for i, v in enumerate(src):
        j = start + i
        if 0 <= j < len(dst):
            dst[j] += v


def pluck(freq, seconds, bright=0.5, rng=None):
    """카플러스-스트롱 현 모델(가야금처럼 뜯는 소리 느낌)."""
    rng = rng or random.Random(1)
    period = max(2, int(RATE / freq))
    line = [rng.uniform(-1, 1) for _ in range(period)]
    # 밝기: 초기 잡음을 살짝 저역 통과
    for i in range(1, period):
        line[i] = bright * line[i] + (1 - bright) * line[i - 1]
    out, idx, decay = [], 0, 0.996
    for _ in range(int(seconds * RATE)):
        a = line[idx]
        b = line[(idx + 1) % period]
        line[idx] = decay * 0.5 * (a + b)
        out.append(a)
        idx = (idx + 1) % period
    # 아주 짧은 어택 페이드와 끝 페이드
    for i in range(min(40, len(out))):
        out[i] *= i / 40
    tail = int(0.3 * RATE)
    for i in range(tail):
        out[-1 - i] *= i / tail
    return out


def bell(freq, seconds, amp=1.0):
    """비화성 배음을 가진 종 소리(편종·풍경 느낌)."""
    partials = [(1.0, 1.0, 1.6), (2.76, 0.45, 2.6), (5.4, 0.22, 4.0), (8.93, 0.1, 6.0), (0.5, 0.3, 1.0)]
    n = int(seconds * RATE)
    out = [0.0] * n
    for ratio, gain, rate in partials:
        w = 2 * math.pi * freq * ratio / RATE
        for i in range(n):
            out[i] += gain * math.sin(w * i) * math.exp(-rate * i / RATE)
    attack = int(0.004 * RATE)
    for i in range(attack):
        out[i] *= i / attack
    return [x * amp / 2.0 for x in out]


def pad(freqs, seconds, lfo_hz=0.08, amp=1.0):
    """여러 음을 살짝 어긋나게 겹친 부드러운 지속음. 루프 길이의 정수배 주기 LFO로 이음매를 없앤다."""
    n = int(seconds * RATE)
    out = [0.0] * n
    q = lambda f: round(f * seconds) / seconds  # 루프 안에서 정수 주기가 되도록 주파수를 맞춤
    for k, f in enumerate(freqs):
        for det in (-0.625, 0.625):
            w = 2 * math.pi * q(f + det) / RATE
            phase = k * 1.3 + det
            for i in range(n):
                out[i] += math.sin(w * i + phase) + 0.25 * math.sin(2 * w * i + phase)
    for i in range(n):
        out[i] *= (0.65 + 0.35 * math.sin(2 * math.pi * lfo_hz * i / RATE)) * amp / (len(freqs) * 2.5)
    return lowpass_loop(out, 1800)


def lowpass_loop(x, cutoff):
    """루프용 저역 통과: 버퍼를 두 바퀴 돌려 처음과 끝의 필터 상태를 이어 준다."""
    return lowpass(x + x, cutoff)[len(x):]


def drum(seconds=1.4, base=55.0, amp=1.0, rng=None):
    """낮은 북 소리: 음높이가 떨어지는 사인 + 짧은 잡음."""
    rng = rng or random.Random(3)
    n = int(seconds * RATE)
    out, phase = [], 0.0
    for i in range(n):
        t = i / RATE
        f = base * (1 + 1.2 * math.exp(-t * 18))
        phase += 2 * math.pi * f / RATE
        body = math.sin(phase) * math.exp(-t * 3.2)
        hit = rng.uniform(-1, 1) * math.exp(-t * 60) * 0.35
        out.append((body + hit) * amp)
    return lowpass(out, 900)


def noise(seconds, rng):
    return [rng.uniform(-1, 1) for _ in range(int(seconds * RATE))]


def lowpass(x, cutoff):
    a = math.exp(-2 * math.pi * cutoff / RATE)
    y, prev = [], 0.0
    for v in x:
        prev = (1 - a) * v + a * prev
        y.append(prev)
    return y


def highpass(x, cutoff):
    low = lowpass(x, cutoff)
    return [a - b for a, b in zip(x, low)]


def bandpass(x, lo, hi):
    return lowpass(highpass(x, lo), hi)


def envelope(x, fn):
    n = len(x)
    return [v * fn(i / RATE, n / RATE) for i, v in enumerate(x)]


def normalize(x, rms_dbfs, peak=0.8):
    rms = math.sqrt(sum(v * v for v in x) / len(x)) or 1e-9
    g = 10 ** (rms_dbfs / 20) / rms
    p = max(abs(v) for v in x) * g
    if p > peak:
        g *= peak / p
    return [v * g for v in x]


def write(path, x):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    pcm = array.array("h", (max(-32767, min(32767, int(v * 32767))) for v in x))
    with wave.open(path, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(RATE)
        w.writeframes(pcm.tobytes())
    print("%-34s %5.1fs" % (os.path.relpath(path, ASSETS), len(x) / RATE))


# ---------------------------------------------------------------- BGM

def bgm_queen():
    """1. 신덕왕후 — 잔잔하고 서정적인 현 뜯는 소리와 따뜻한 지속음."""
    rng = random.Random(11)
    out = buf(LOOP_S)
    add_loop(out, pad([note(-1, 0), note(-1, 2), note(-1, 4)], LOOP_S, lfo_hz=1 / 12, amp=0.9), 0)
    melody = [0, 2, 3, 4, 3, 2, 1, 0, 4, 3, 2, 0]
    step = LOOP_S / len(melody)
    for k, d in enumerate(melody):
        add_loop(out, [v * 0.55 for v in pluck(note(0, d), 3.2, 0.55, rng)], int(k * step * RATE))
        if k % 3 == 0:
            add_loop(out, [v * 0.3 for v in pluck(note(-1, d), 3.0, 0.4, rng)], int((k * step + step / 2) * RATE))
    return out


def bgm_strife():
    """2. 왕자의 난 — 낮은 지속음과 느린 북으로 긴장감, 과하지 않게."""
    out = buf(LOOP_S)
    add_loop(out, pad([hz(-33), hz(-26), hz(-21)], LOOP_S, lfo_hz=1 / 8, amp=1.1), 0)
    for k in range(8):
        add_loop(out, drum(1.6, 50, 0.7 if k % 2 == 0 else 0.45), int(k * 3.0 * RATE))
    rng = random.Random(5)
    for t, d in [(1.5, 1), (7.5, 0), (13.5, 3), (19.5, 1)]:
        add_loop(out, [v * 0.25 for v in pluck(note(-1, d), 3.5, 0.3, rng)], int(t * RATE))
    return out


def bgm_bridge():
    """3. 광통교 — 물 흐르듯 이어지는 가벼운 아르페지오."""
    rng = random.Random(21)
    out = buf(LOOP_S)
    add_loop(out, pad([note(-1, 1), note(-1, 3)], LOOP_S, lfo_hz=1 / 6, amp=0.6), 0)
    pattern = [0, 2, 4, 2, 1, 3, 4, 3]
    step = 0.5
    for k in range(int(LOOP_S / step)):
        d = pattern[k % len(pattern)] + (5 if (k // 16) % 2 else 0)
        add_loop(out, [v * 0.32 for v in pluck(note(0, d), 1.8, 0.6, rng)], int(k * step * RATE))
    # 아주 옅은 물결 잡음
    water = bandpass(noise(LOOP_S, random.Random(7)), 400, 2500)
    water = envelope(water, lambda t, T: 0.5 + 0.5 * math.sin(2 * math.pi * t / 4.0))
    add_loop(out, [v * 0.05 for v in water], 0)
    return out


def bgm_timeline():
    """4. 600년의 시간 — 느린 종소리와 장중한 지속음."""
    out = buf(LOOP_S)
    add_loop(out, pad([note(-2, 0), note(-1, 0), note(-1, 3)], LOOP_S, lfo_hz=1 / 12, amp=1.0), 0)
    for t, d in [(0, 0), (6, 3), (12, 1), (18, 4)]:
        add_loop(out, bell(note(0, d), 6.0, 0.45), int(t * RATE))
    return out


def bgm_architecture():
    """5. 건축 — 절제된 나무 울림과 규칙적인 박."""
    rng = random.Random(31)
    out = buf(LOOP_S)
    add_loop(out, pad([note(-1, 0), note(-1, 3)], LOOP_S, lfo_hz=1 / 24, amp=0.55), 0)
    for k in range(16):
        t = k * 1.5
        wood = envelope(bandpass(noise(0.25, rng), 600, 1600), lambda s, T: math.exp(-s * 40))
        add_loop(out, [v * (0.9 if k % 4 == 0 else 0.5) for v in wood], int(t * RATE))
    for t, d in [(0.75, 0), (6.75, 2), (12.75, 4), (18.75, 3)]:
        add_loop(out, [v * 0.35 for v in pluck(note(0, d), 3.0, 0.5, rng)], int(t * RATE))
    return out


def bgm_landscape():
    """6. 숲과 풍경 — 넓게 퍼지는 지속음과 옅은 바람."""
    out = buf(LOOP_S)
    add_loop(out, pad([note(-1, 0), note(-1, 2), note(0, 0), note(0, 4)], LOOP_S, lfo_hz=1 / 12, amp=0.9), 0)
    wind = bandpass(noise(LOOP_S, random.Random(41)), 200, 1200)
    wind = envelope(wind, lambda t, T: 0.4 + 0.6 * (0.5 + 0.5 * math.sin(2 * math.pi * t / 12.0)))
    add_loop(out, [v * 0.12 for v in wind], 0)
    for t, d in [(3, 4), (11, 2), (19, 3)]:
        add_loop(out, bell(note(1, d), 4.0, 0.12), int(t * RATE))
    return out


def bgm_hanok():
    """기본 해설 — 잔잔한 한옥풍. 따뜻한 낮은 지속음 위에 가야금 뜯는 소리가 드문드문, 처마 끝 풍경과 옅은 바람.

    해설 전체(약 2분 40초)에 깔리므로 반복이 덜 들리도록 루프를 48초로 길게 잡고, 북·빠른 음형은 넣지 않는다.
    """
    loop_s = LOOP_S * 2
    rng = random.Random(91)
    out = buf(loop_s)
    add_loop(out, pad([note(-2, 0), note(-1, 0), note(-1, 3)], loop_s, lfo_hz=1 / 16, amp=0.85), 0)
    # 평조 느낌의 느린 가락: (시작 초, 음, 세기). 두 번째 절반은 한 음 낮춰 되받는다.
    phrase = [(0.0, 4, 0.5), (2.6, 3, 0.4), (4.4, 2, 0.45), (8.0, 0, 0.5),
              (13.0, 2, 0.4), (15.2, 3, 0.35), (17.0, 4, 0.45), (21.0, 3, 0.4)]
    for half in (0, 1):
        base = half * loop_s / 2
        for t, d, a in phrase:
            dd = d - half if d - half >= 0 else d
            add_loop(out, [v * a for v in pluck(note(0, dd), 4.0, 0.45, rng)], int((base + t) * RATE))
            if t in (0.0, 13.0):  # 아래 옥타브로 받쳐 주는 소리
                add_loop(out, [v * 0.25 for v in pluck(note(-1, dd), 4.5, 0.35, rng)], int((base + t + 0.12) * RATE))
    # 처마 끝 풍경: 높고 옅게, 긴 간격으로
    for t, d in [(6.0, 4), (19.5, 2), (31.0, 3), (43.5, 1)]:
        add_loop(out, bell(note(1, d), 5.0, 0.09), int(t * RATE))
    wind = bandpass(noise(loop_s, random.Random(93)), 180, 900)
    wind = envelope(wind, lambda t, T: 0.3 + 0.7 * (0.5 + 0.5 * math.sin(2 * math.pi * t / 16.0)))
    add_loop(out, [v * 0.06 for v in wind], 0)
    return out


# ---------------------------------------------------------------- 심우장(만해 한용운) 전용 악기·BGM
# 정릉과 구분되도록 대금(입김 섞인 관악)·해금/아쟁풍 찰현(활로 켜는 현)·거문고풍 낮은 뜯음을 더한다.
# 계면조 느낌의 5음(라·도·레·미·솔 계열)과 평조 5음을 곡마다 달리 쓴다.

GYEMYEON = [0, 3, 5, 7, 10]  # A 기준 라 도 레 미 솔(계면조 느낌)


def gnote(octave_shift, degree):
    return hz(GYEMYEON[degree % 5] + 12 * (octave_shift + degree // 5))


def daegeum(freq, seconds, amp=1.0, vib_depth=0.012, rng=None):
    """대금 느낌: 부드러운 기음과 약한 배음, 입김 잡음, 끝으로 갈수록 깊어지는 떨림(농음)."""
    rng = rng or random.Random(7)
    n = int(seconds * RATE)
    breath = bandpass(noise(seconds, rng), 900, 3200)
    out, phase = [], 0.0
    att, rel = int(0.35 * RATE), int(0.6 * RATE)
    for i in range(n):
        t = i / RATE
        depth = vib_depth * min(1.0, t / max(0.5, seconds * 0.6))
        f = freq * (1 + depth * math.sin(2 * math.pi * 5.2 * t))
        phase += 2 * math.pi * f / RATE
        env = min(1.0, i / att) * min(1.0, (n - i) / rel)
        tone = math.sin(phase) + 0.18 * math.sin(2 * phase) + 0.06 * math.sin(3 * phase)
        out.append((tone + 0.22 * breath[i]) * env * amp)
    return lowpass(out, 2600)


def bowed(freq, seconds, amp=1.0, vib_hz=4.6, rng=None):
    """해금·아쟁풍 찰현: 톱니에 가까운 배음, 느린 활 어택, 떨림."""
    n = int(seconds * RATE)
    out, phase = [], 0.0
    att, rel = int(0.5 * RATE), int(0.8 * RATE)
    for i in range(n):
        t = i / RATE
        f = freq * (1 + 0.008 * math.sin(2 * math.pi * vib_hz * t))
        phase += 2 * math.pi * f / RATE
        env = min(1.0, i / att) * min(1.0, (n - i) / rel)
        tone = sum(math.sin(k * phase) / k for k in range(1, 7))
        out.append(tone * env * amp * 0.5)
    return lowpass(out, 1500)


def geomungo(freq, seconds, rng=None):
    """거문고풍 낮고 두터운 뜯음(술대로 치는 느낌의 짧은 잡음 포함)."""
    rng = rng or random.Random(13)
    body = pluck(freq, seconds, 0.3, rng)
    hit = envelope(bandpass(noise(0.05, rng), 200, 1200), lambda t, T: math.exp(-t * 90))
    add_once(body, [v * 0.4 for v in hit], 0)
    return lowpass(body, 1200)


def janggu_tap(rng, amp=1.0):
    """장구 채편 느낌의 짧은 소리."""
    x = envelope(bandpass(noise(0.12, rng), 700, 2400), lambda t, T: math.exp(-t * 45))
    return [v * amp for v in x]


def sj_bgm_basic():
    """심우장 기본 해설 — 잔잔한 가야금과 대금. 48초 루프."""
    L = LOOP_S * 2
    rng = random.Random(201)
    out = buf(L)
    add_loop(out, pad([gnote(-2, 0), gnote(-1, 0), gnote(-1, 2)], L, lfo_hz=1 / 16, amp=0.7), 0)
    for t, d, s in [(1.0, 3, 5.5), (9.0, 2, 4.0), (14.0, 4, 6.0), (25.0, 3, 5.0), (33.0, 1, 4.5), (39.0, 2, 6.5)]:
        add_loop(out, [v * 0.32 for v in daegeum(gnote(0, d), s, rng=rng)], int(t * RATE))
    for k, (t, d) in enumerate([(0.0, 0), (4.5, 2), (7.0, 1), (12.0, 0), (20.0, 3), (24.5, 2), (31.0, 0), (36.0, 1), (44.0, 0)]):
        add_loop(out, [v * 0.36 for v in pluck(gnote(0, d), 3.6, 0.5, rng)], int(t * RATE))
    return out


def sj_bgm_life():
    """1편 생애 — 거문고풍 낮은 뜯음과 찰현, 사색적인 느린 선율."""
    rng = random.Random(211)
    out = buf(LOOP_S)
    add_loop(out, pad([gnote(-2, 0), gnote(-2, 3)], LOOP_S, lfo_hz=1 / 12, amp=0.6), 0)
    for t, d in [(0.0, 0), (3.0, 1), (6.0, 2), (9.0, 1), (12.0, 3), (15.0, 2), (18.0, 0), (21.0, 4)]:
        add_loop(out, [v * 0.55 for v in geomungo(gnote(-1, d), 3.4, rng)], int(t * RATE))
    for t, d, s in [(1.5, 2, 4.5), (13.5, 1, 5.0)]:
        add_loop(out, [v * 0.22 for v in bowed(gnote(0, d), s)], int(t * RATE))
    return out


def sj_bgm_north():
    """2편 북향의 집 — 절제된 대금 긴 소리와 깊은 여백, 아주 옅은 바람."""
    rng = random.Random(221)
    L = LOOP_S * 2
    out = buf(L)
    add_loop(out, pad([gnote(-2, 0), gnote(-1, 4)], L, lfo_hz=1 / 24, amp=0.35), 0)
    for t, d, s in [(2.0, 2, 7.0), (18.0, 4, 6.0), (31.0, 1, 8.0)]:
        add_loop(out, [v * 0.38 for v in daegeum(gnote(0, d), s, vib_depth=0.016, rng=rng)], int(t * RATE))
    wind = bandpass(noise(L, random.Random(223)), 150, 700)
    wind = envelope(wind, lambda t, T: 0.2 + 0.8 * (0.5 + 0.5 * math.sin(2 * math.pi * t / 24.0)))
    add_loop(out, [v * 0.05 for v in wind], 0)
    return out


def sj_bgm_march():
    """3편 3·1운동 — 낮은 북과 장구, 긴장감 있는 낮은 지속음(과하지 않게)."""
    rng = random.Random(231)
    out = buf(LOOP_S)
    add_loop(out, pad([hz(-36), hz(-29), hz(-24)], LOOP_S, lfo_hz=1 / 6, amp=1.0), 0)
    for k in range(12):
        add_loop(out, drum(1.4, 46, 0.75 if k % 3 == 0 else 0.4, rng), int(k * 2.0 * RATE))
    for k in range(24):
        if k % 4 in (1, 3):
            add_loop(out, janggu_tap(rng, 0.35 if k % 8 == 3 else 0.22), int((k * 1.0 + 0.5) * RATE))
    for t, d in [(4.0, 0), (16.0, 1)]:
        add_loop(out, [v * 0.2 for v in bowed(gnote(-1, d), 6.0, vib_hz=5.5)], int(t * RATE))
    return out


def sj_bgm_poetry():
    """4편 시와 글 — 서정적인 가야금 가락과 은은한 찰현."""
    rng = random.Random(241)
    out = buf(LOOP_S)
    add_loop(out, pad([note(-1, 0), note(-1, 2), note(-1, 4)], LOOP_S, lfo_hz=1 / 12, amp=0.6), 0)
    melody = [4, 3, 2, 3, 4, 6, 5, 4, 3, 2, 1, 2]
    step = LOOP_S / len(melody)
    for k, d in enumerate(melody):
        add_loop(out, [v * 0.42 for v in pluck(note(0, d), 3.0, 0.6, rng)], int(k * step * RATE))
    for t, d, s in [(0.5, 2, 7.0), (12.5, 0, 7.5)]:
        add_loop(out, [v * 0.18 for v in bowed(note(0, d), s)], int(t * RATE))
    return out


def sj_bgm_last():
    """5편 마지막 시간 — 고요하고 쓸쓸한 아쟁풍 낮은 찰현과 드문 종소리."""
    rng = random.Random(251)
    L = LOOP_S * 2
    out = buf(L)
    add_loop(out, pad([gnote(-2, 0), gnote(-2, 2)], L, lfo_hz=1 / 20, amp=0.5), 0)
    for t, d, s in [(0.0, 2, 8.0), (10.0, 1, 7.0), (20.0, 0, 9.0), (32.0, 3, 6.0), (40.0, 2, 7.0)]:
        add_loop(out, [v * 0.26 for v in bowed(gnote(-1, d), s, vib_hz=4.0)], int(t * RATE))
    for t, d in [(15.0, 0), (37.0, 2)]:
        add_loop(out, bell(gnote(0, d), 6.0, 0.1), int(t * RATE))
    return out


def sj_bgm_legacy():
    """6편 오늘의 유산 — 희망적이고 따뜻한 평조 가야금과 위로 오르는 대금."""
    rng = random.Random(261)
    out = buf(LOOP_S)
    add_loop(out, pad([note(-1, 0), note(-1, 2), note(0, 0), note(0, 2)], LOOP_S, lfo_hz=1 / 12, amp=0.75), 0)
    pattern = [0, 2, 4, 5, 4, 2, 3, 4]
    for k in range(16):
        add_loop(out, [v * 0.32 for v in pluck(note(0, pattern[k % 8]), 2.4, 0.6, rng)], int(k * 1.5 * RATE))
    for t, d, s in [(2.0, 2, 4.0), (7.0, 3, 4.0), (12.0, 4, 6.0), (19.0, 5, 4.5)]:
        add_loop(out, [v * 0.26 for v in daegeum(note(1, d), s, rng=rng)], int(t * RATE))
    return out


def sfx_door():
    """한옥 나무 문 여닫는 소리(연출): 삐걱임과 문틀에 닿는 둔탁한 소리."""
    rng = random.Random(301)
    x = buf(1.8)
    creak, phase = [], 0.0
    n = int(0.9 * RATE)
    for i in range(n):
        t = i / n
        f = 180 + 120 * math.sin(math.pi * t) + rng.uniform(-30, 30)
        phase += 2 * math.pi * f / RATE
        creak.append(math.copysign(1, math.sin(phase)) * 0.25 * math.sin(math.pi * t))
    add_once(x, bandpass(creak, 300, 2500), int(0.1 * RATE))
    knock = envelope(bandpass(noise(0.25, rng), 90, 700), lambda t, T: math.exp(-t * 25))
    add_once(x, [v * 1.2 for v in knock], int(1.1 * RATE))
    return x


def sfx_paper():
    """종이 넘기는 소리(연출)."""
    rng = random.Random(311)
    x = buf(1.6)
    for k, (start, dur) in enumerate([(0.1, 0.35), (0.9, 0.3)]):
        s = highpass(noise(dur, rng), 1500)
        s = envelope(s, lambda t, T: math.sin(math.pi * t / T) ** 1.5)
        add_once(x, [v * (0.9 if k == 0 else 0.6) for v in s], int(start * RATE))
    return x


def sfx_brush():
    """붓으로 종이에 글씨 쓰는 소리(연출): 부드럽게 스치는 획 몇 번."""
    rng = random.Random(321)
    x = buf(2.6)
    for start, dur in [(0.1, 0.5), (0.75, 0.3), (1.2, 0.6), (2.0, 0.35)]:
        s = bandpass(noise(dur, rng), 1200, 5000)
        s = envelope(s, lambda t, T: math.sin(math.pi * t / T) ** 0.8)
        add_once(x, [v * 0.5 for v in s], int(start * RATE))
    return x


def sfx_floor_steps():
    """나무 마루를 걷는 발걸음(연출): 둔탁한 울림과 가끔 마루 삐걱임."""
    rng = random.Random(331)
    x = buf(3.0)
    for k in range(4):
        step = envelope(bandpass(noise(0.2, rng), 120, 900), lambda t, T: math.exp(-t * 22))
        body = [0.35 * math.sin(2 * math.pi * 140 * i / RATE) * math.exp(-i / RATE * 18) for i in range(int(0.25 * RATE))]
        add_once(x, [v * (0.9 - 0.1 * k) for v in step], int((0.2 + k * 0.65) * RATE))
        add_once(x, body, int((0.2 + k * 0.65) * RATE))
    return x


# ---------------------------------------------------------------- SFX

def sfx_palace_tone():
    """은은한 종 한 번(장면 시작 신호)."""
    x = bell(note(0, 0), 3.5, 1.0)
    add_once(x, bell(note(1, 0), 3.0, 0.3), int(0.02 * RATE))
    return x


def sfx_low_drum():
    """낮은 북 두 번."""
    x = buf(2.6)
    add_once(x, drum(1.6, 52, 1.0), 0)
    add_once(x, drum(1.6, 52, 0.7), int(0.9 * RATE))
    return x


def sfx_footsteps():
    """흙길 발걸음 4번(연출)."""
    rng = random.Random(51)
    x = buf(2.8)
    for k in range(4):
        step = envelope(bandpass(noise(0.18, rng), 150, 1400), lambda t, T: math.exp(-t * 28))
        add_once(x, [v * (0.9 - 0.1 * k) for v in step], int((0.15 + k * 0.6) * RATE))
    return x


def sfx_wind():
    """지나가는 바람."""
    x = bandpass(noise(4.0, random.Random(61)), 250, 1500)
    return envelope(x, lambda t, T: math.sin(math.pi * t / T) ** 2)


def sfx_birds():
    """새소리 느낌의 짧은 지저귐(합성)."""
    rng = random.Random(71)
    x = buf(3.0)
    for k in range(5):
        start = 0.2 + k * 0.5 + rng.uniform(-0.05, 0.05)
        f0 = rng.uniform(2600, 3400)
        n = int(0.12 * RATE)
        chirp, phase = [], 0.0
        for i in range(n):
            t = i / n
            f = f0 + 900 * math.sin(math.pi * t)
            phase += 2 * math.pi * f / RATE
            chirp.append(math.sin(phase) * math.sin(math.pi * t) * 0.5)
        add_once(x, chirp, int(start * RATE))
    return x


def sfx_leaves():
    """나뭇잎 스치는 소리."""
    rng = random.Random(81)
    x = highpass(noise(3.0, rng), 1800)
    gate = [0.0] * len(x)
    for _ in range(40):
        c = rng.uniform(0.2, 2.8)
        w = rng.uniform(0.03, 0.12)
        for i in range(int((c - w) * RATE), int((c + w) * RATE)):
            if 0 <= i < len(gate):
                gate[i] = max(gate[i], math.cos((i / RATE - c) / w * math.pi / 2) ** 2)
    x = [v * g for v, g in zip(x, gate)]
    return envelope(x, lambda t, T: math.sin(math.pi * t / T))


def main():
    import sys
    only = set(sys.argv[1:])  # 이름을 주면 그 소리만 다시 만든다(예: bgm_hanok)
    for name, fn in [("bgm_queen", bgm_queen), ("bgm_strife", bgm_strife), ("bgm_bridge", bgm_bridge),
                     ("bgm_timeline", bgm_timeline), ("bgm_architecture", bgm_architecture),
                     ("bgm_landscape", bgm_landscape), ("bgm_hanok", bgm_hanok),
                     ("sj_bgm_basic", sj_bgm_basic), ("sj_bgm_life", sj_bgm_life), ("sj_bgm_north", sj_bgm_north),
                     ("sj_bgm_march", sj_bgm_march), ("sj_bgm_poetry", sj_bgm_poetry), ("sj_bgm_last", sj_bgm_last),
                     ("sj_bgm_legacy", sj_bgm_legacy)]:
        if not only or name in only:
            write(os.path.join(ASSETS, "bgm", name + ".wav"), normalize(fn(), -22))
    for name, fn in [("palace_tone", sfx_palace_tone), ("low_drum", sfx_low_drum), ("footsteps", sfx_footsteps),
                     ("wind", sfx_wind), ("birds", sfx_birds), ("leaves", sfx_leaves),
                     ("door", sfx_door), ("paper", sfx_paper), ("brush", sfx_brush), ("floor_steps", sfx_floor_steps)]:
        if not only or name in only:
            write(os.path.join(ASSETS, "sfx", name + ".wav"), normalize(fn(), -24, 0.7))


if __name__ == "__main__":
    main()

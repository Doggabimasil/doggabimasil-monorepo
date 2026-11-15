package kr.doggabi.masil.narration;

import java.util.ArrayList;
import java.util.List;

/** 배경음 더킹·페이드·효과음 시점 계산. 안드로이드 의존 없이 단위 테스트한다. */
public final class MixerMath {

    /** 말소리 직전에 미리 줄이는 시간. */
    public static final long LOOKAHEAD_MS = 200;
    /** 말이 끊긴 뒤 바로 올리지 않고 기다리는 시간(짧은 숨 사이에 배경음이 출렁이지 않게). */
    public static final long HOLD_MS = 450;
    /** 말하는 동안 배경음 배율(약 -12 dB). */
    public static final float DUCK_FACTOR = 0.25f;
    /** 진행 위치가 이만큼 넘게 뛰면 이동(탐색)으로 보고 그 사이 효과음을 건너뛴다. */
    public static final long SEEK_JUMP_MS = 1500;

    private MixerMath() {
    }

    /** position 근처에서 말하고 있으면(또는 곧 말하면) true. */
    public static boolean speechActive(long position, long[][] speech) {
        if (speech == null) return false;
        for (long[] seg : speech) {
            if (position + LOOKAHEAD_MS >= seg[0] && position <= seg[1] + HOLD_MS) return true;
            if (seg[0] > position + LOOKAHEAD_MS) break;
        }
        return false;
    }

    /** prev(미포함)~now(포함) 사이에 지나간 효과음. 뒤로 가거나 크게 건너뛰면 없음. */
    public static List<NarrationTopic.SfxCue> cuesCrossed(long prev, long now, List<NarrationTopic.SfxCue> cues) {
        List<NarrationTopic.SfxCue> out = new ArrayList<>();
        if (cues == null || now < prev || now - prev > SEEK_JUMP_MS) return out;
        for (NarrationTopic.SfxCue cue : cues) {
            boolean crossed = prev < 0 ? cue.atMs <= now && now - cue.atMs <= SEEK_JUMP_MS
                    : cue.atMs > prev && cue.atMs <= now;
            if (crossed) out.add(cue);
        }
        return out;
    }

    /** 1차 지연으로 target에 다가간다. tauMs가 클수록 천천히. */
    public static float approach(float current, float target, long dtMs, long tauMs) {
        if (tauMs <= 0) return target;
        float alpha = (float) (1 - Math.exp(-(double) dtMs / tauMs));
        float next = current + (target - current) * alpha;
        return Math.abs(next - target) < 0.002f ? target : next;
    }

    /** 배경음 목표 음량(0~1): 전체 × BGM 설정 × 기본 배율 × (말하는 중이면 더킹). */
    public static float bgmTarget(AudioSettings.Levels levels, boolean speaking) {
        if (!levels.bgmEnabled) return 0f;
        float base = levels.master * levels.bgm * 0.6f;
        return speaking ? base * DUCK_FACTOR : base;
    }

    public static float sfxVolume(AudioSettings.Levels levels) {
        return levels.sfxEnabled ? levels.master * levels.sfx * 0.55f : 0f;
    }

    public static float narrationVolume(AudioSettings.Levels levels) {
        return levels.narrationEnabled ? levels.master * levels.narration : 0f;
    }
}

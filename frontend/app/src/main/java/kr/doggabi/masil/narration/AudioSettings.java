package kr.doggabi.masil.narration;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.List;

/** 오디오 설정(배경음·효과음 켜기, 음량 4종). 기기에 저장해 주제를 바꿔도 유지한다. */
public final class AudioSettings {

    /** 한 시점의 설정 값(0~1). */
    public static final class Levels {
        public final boolean bgmEnabled;
        public final boolean sfxEnabled;
        public final float master;
        public final float narration;
        public final float bgm;
        public final float sfx;

        public Levels(boolean bgmEnabled, boolean sfxEnabled, float master, float narration, float bgm, float sfx) {
            this.bgmEnabled = bgmEnabled;
            this.sfxEnabled = sfxEnabled;
            this.master = clamp(master);
            this.narration = clamp(narration);
            this.bgm = clamp(bgm);
            this.sfx = clamp(sfx);
        }

        public static Levels defaults() {
            return new Levels(true, true, 1f, 1f, 0.7f, 0.7f);
        }

        private static float clamp(float v) {
            return Math.max(0f, Math.min(1f, v));
        }
    }

    public interface Listener {
        void onAudioSettingsChanged(Levels levels);
    }

    private static final String PREFS = "narration_audio_settings";

    private final SharedPreferences prefs;
    private final List<Listener> listeners = new ArrayList<>();
    private Levels levels;

    public AudioSettings(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Levels d = Levels.defaults();
        levels = new Levels(prefs.getBoolean("bgm_on", d.bgmEnabled), prefs.getBoolean("sfx_on", d.sfxEnabled),
                prefs.getFloat("master", d.master), prefs.getFloat("narration", d.narration),
                prefs.getFloat("bgm", d.bgm), prefs.getFloat("sfx", d.sfx));
    }

    public Levels get() {
        return levels;
    }

    public void set(Levels next) {
        levels = next;
        prefs.edit().putBoolean("bgm_on", next.bgmEnabled).putBoolean("sfx_on", next.sfxEnabled)
                .putFloat("master", next.master).putFloat("narration", next.narration)
                .putFloat("bgm", next.bgm).putFloat("sfx", next.sfx).apply();
        for (Listener l : new ArrayList<>(listeners)) l.onAudioSettingsChanged(next);
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }
}

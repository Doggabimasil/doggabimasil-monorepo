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
        public final boolean narrationEnabled;
        public final float master;
        public final float narration;
        public final float bgm;
        public final float sfx;

        public Levels(boolean bgmEnabled, boolean sfxEnabled, float master, float narration, float bgm, float sfx) {
            this(bgmEnabled, sfxEnabled, master, narration, bgm, sfx, true);
        }

        public Levels(boolean bgmEnabled, boolean sfxEnabled, float master, float narration, float bgm, float sfx,
                      boolean narrationEnabled) {
            this.bgmEnabled = bgmEnabled;
            this.sfxEnabled = sfxEnabled;
            this.narrationEnabled = narrationEnabled;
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
        prefs = preferences(context);
        reload();
    }

    private static SharedPreferences preferences(Context context) {
        return context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static boolean captionsEnabled(Context context) {
        return preferences(context).getBoolean("captions_on", true);
    }

    public static void setCaptionsEnabled(Context context, boolean enabled) {
        preferences(context).edit().putBoolean("captions_on", enabled).apply();
    }

    public void reload() {
        Levels d = Levels.defaults();
        levels = new Levels(prefs.getBoolean("bgm_on", d.bgmEnabled), prefs.getBoolean("sfx_on", d.sfxEnabled),
                prefs.getFloat("master", d.master), prefs.getFloat("narration", d.narration),
                prefs.getFloat("bgm", d.bgm), prefs.getFloat("sfx", d.sfx),
                prefs.getBoolean("narration_on", d.narrationEnabled));
        notifyListeners();
    }

    public static boolean largeTranscript(Context context) {
        return preferences(context).getBoolean("large_transcript", false);
    }

    public static void setLargeTranscript(Context context, boolean large) {
        preferences(context).edit().putBoolean("large_transcript", large).apply();
    }

    public void setNarrationEnabled(boolean enabled) {
        set(new Levels(levels.bgmEnabled, levels.sfxEnabled, levels.master, levels.narration,
                levels.bgm, levels.sfx, enabled));
    }

    public Levels get() {
        return levels;
    }

    public void set(Levels next) {
        levels = next;
        prefs.edit().putBoolean("bgm_on", next.bgmEnabled).putBoolean("sfx_on", next.sfxEnabled)
                .putFloat("master", next.master).putFloat("narration", next.narration)
                .putFloat("bgm", next.bgm).putFloat("sfx", next.sfx)
                .putBoolean("narration_on", next.narrationEnabled).apply();
        notifyListeners();
    }

    private void notifyListeners() {
        for (Listener listener : new ArrayList<>(listeners)) listener.onAudioSettingsChanged(levels);
    }

    public void addListener(Listener l) {
        listeners.add(l);
    }

    public void removeListener(Listener l) {
        listeners.remove(l);
    }
}

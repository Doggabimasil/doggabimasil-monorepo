package kr.doggabi.masil.narration;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.media.SoundPool;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 주제별 해설 뒤에 까는 배경음(반복 재생)과 연출 효과음을 해설 진행에 맞춰 섞는다.
 * 해설(NarrationPlayer)이 재생 상태의 기준이며 오디오 포커스도 해설이 가진다. 믹서는 그 상태만 따라간다.
 * - 해설 시작: 배경음 페이드 인, 말하는 구간에서는 더킹, 문단 사이에는 다시 올라옴
 * - 일시정지: 짧게 페이드 아웃 후 배경음도 멈춤(효과음 정지) / 재개: 같은 위치에서 다시 페이드 인
 * - 끝: 천천히 페이드 아웃 / 주제 변경: 이전 배경음을 즉시 정리해 겹쳐 들리지 않게 함
 */
public final class AmbientMixer implements AudioSettings.Listener {

    public interface Position {
        long currentMs();
    }

    static final String[] SFX = {"palace_tone", "low_drum", "footsteps", "wind", "birds", "leaves",
            "door", "paper", "brush", "floor_steps"};
    private static final long TICK_MS = 40;

    private final Context context;
    private final AudioSettings settings;
    private final Position position;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final SoundPool pool;
    private final Map<String, Integer> soundIds = new HashMap<>();
    private final Set<Integer> loaded = new HashSet<>();
    private final List<Integer> streams = new ArrayList<>();
    private final Set<NarrationTopic.SfxCue> fired = new HashSet<>();

    private NarrationTopic topic;
    private MediaPlayer bgm;
    private boolean bgmPrepared;
    private boolean active;
    private float duck;
    private float fade;
    private float fadeTarget;
    private long fadeTauMs = 600;
    private long lastPos = -1;
    private long lastTick;
    private boolean ticking;

    private final Runnable tick = this::tick;

    public AmbientMixer(Context context, AudioSettings settings, Position position) {
        this.context = context.getApplicationContext();
        this.settings = settings;
        this.position = position;
        pool = new SoundPool.Builder().setMaxStreams(3).setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        pool.setOnLoadCompleteListener((p, sampleId, status) -> {
            if (status == 0) loaded.add(sampleId);
        });
        for (String name : SFX) {
            try (AssetFileDescriptor fd = this.context.getAssets().openFd("narration/sfx/" + name + ".wav")) {
                soundIds.put(name, pool.load(fd, 1));
            } catch (IOException e) {
                // 효과음 파일이 없으면 그 효과음만 건너뛴다.
            }
        }
        settings.addListener(this);
    }

    /** 재생할 주제를 정한다. 같은 주제면 그대로 두고, 다르면 이전 배경음을 즉시 정리한다. null이면 배경음 없음(기본 해설). */
    public void setTopic(NarrationTopic next) {
        if (next == topic) return;
        stopNow();
        topic = next;
        if (next == null || next.bgmAsset == null) return;
        MediaPlayer mp = new MediaPlayer();
        bgm = mp;
        mp.setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
        mp.setLooping(true);
        mp.setVolume(0f, 0f);
        mp.setOnPreparedListener(p -> {
            if (bgm != p) return;
            bgmPrepared = true;
            if (active) {
                p.start();
                startTicking();
            }
        });
        mp.setOnErrorListener((p, what, extra) -> {
            if (bgm == p) releaseBgm();
            return true;
        });
        try (AssetFileDescriptor fd = context.getAssets().openFd(next.bgmAsset)) {
            mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            mp.prepareAsync();
        } catch (IOException | RuntimeException e) {
            releaseBgm();
        }
    }

    /** 해설이 재생을 시작·재개했을 때. */
    public void onNarrationPlaying() {
        if (topic == null) return;
        active = true;
        fadeTarget = 1f;
        fadeTauMs = 600;
        lastPos = -1;
        if (bgm != null && bgmPrepared && !bgm.isPlaying()) bgm.start();
        startTicking();
    }

    /** 해설 일시정지(질문·포커스 손실·이어폰 분리 포함). 효과음은 바로 멈추고 배경음은 짧게 페이드 아웃. */
    public void onNarrationPaused() {
        active = false;
        fadeTarget = 0f;
        fadeTauMs = 180;
        stopStreams();
        startTicking();
    }

    /** 해설이 끝났을 때. 배경음을 천천히 내린다. */
    public void onNarrationCompleted() {
        active = false;
        fadeTarget = 0f;
        fadeTauMs = 900;
        fired.clear();
        startTicking();
    }

    /** 해설 오류·전환 중. 즉시 정리한다. */
    public void stopNow() {
        active = false;
        stopStreams();
        releaseBgm();
        fade = 0f;
        duck = 0f;
        fired.clear();
        lastPos = -1;
        handler.removeCallbacks(tick);
        ticking = false;
    }

    public void release() {
        settings.removeListener(this);
        stopNow();
        topic = null;
        pool.release();
    }

    @Override
    public void onAudioSettingsChanged(AudioSettings.Levels levels) {
        if (!levels.sfxEnabled) stopStreams();
        if (active) startTicking();
    }

    /** 테스트·로그용: 현재 배경음 음량(0~1). */
    public float currentBgmVolume() {
        return duck * fade;
    }

    private void startTicking() {
        if (ticking) return;
        ticking = true;
        lastTick = SystemClock.elapsedRealtime();
        handler.post(tick);
    }

    private void tick() {
        long now = SystemClock.elapsedRealtime();
        long dt = Math.max(1, now - lastTick);
        lastTick = now;
        AudioSettings.Levels levels = settings.get();
        long pos = position.currentMs();

        if (active && topic != null) {
            boolean speaking = MixerMath.speechActive(pos, topic.speech);
            float target = MixerMath.bgmTarget(levels, speaking);
            duck = MixerMath.approach(duck, target, dt, target < duck ? 150 : 700);
            if (lastPos >= 0 && pos + 500 < lastPos) {
                // 뒤로 이동하면 그 뒤의 효과음을 다시 울릴 수 있게 한다.
                for (NarrationTopic.SfxCue cue : new ArrayList<>(fired)) if (cue.atMs > pos) fired.remove(cue);
            }
            float sfxVolume = MixerMath.sfxVolume(levels);
            for (NarrationTopic.SfxCue cue : MixerMath.cuesCrossed(lastPos, pos, topic.sfxCues)) {
                if (!fired.add(cue) || sfxVolume <= 0f) continue;
                Integer id = soundIds.get(cue.sfx);
                if (id != null && loaded.contains(id)) {
                    int stream = pool.play(id, sfxVolume, sfxVolume, 1, 0, 1f);
                    if (stream != 0) streams.add(stream);
                }
            }
            lastPos = pos;
        }
        fade = MixerMath.approach(fade, fadeTarget, dt, fadeTauMs);
        float volume = duck * fade;
        if (bgm != null && bgmPrepared) {
            try {
                bgm.setVolume(volume, volume);
                if (!active && fade <= 0.003f && bgm.isPlaying()) bgm.pause();
            } catch (IllegalStateException e) {
                releaseBgm();
            }
        }
        if (active || fade > 0.003f) {
            handler.postDelayed(tick, TICK_MS);
        } else {
            ticking = false;
        }
    }

    private void stopStreams() {
        for (int stream : streams) pool.stop(stream);
        streams.clear();
    }

    private void releaseBgm() {
        if (bgm == null) return;
        MediaPlayer old = bgm;
        bgm = null;
        bgmPrepared = false;
        try {
            old.release();
        } catch (RuntimeException ignored) {
            // 이미 정리된 플레이어
        }
    }
}

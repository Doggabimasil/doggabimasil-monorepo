package kr.doggabi.masil.narration;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.AssetFileDescriptor;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;

/**
 * 해설 한 개(기본 해설 또는 주제별 해설)를 재생한다. 다른 해설로 바꿀 때는 load()로 교체한다. 자동 재생하지 않으며 사용자가 play()를 불러야 시작한다.
 * 도감 다시 듣기에서도 같은 플레이어를 쓸 수 있게 화면과 분리한다.
 */
public final class NarrationPlayer {

    public enum State { IDLE, LOADING, READY, PLAYING, PAUSED, COMPLETED, ERROR }

    public interface Listener {
        void onStateChanged(State state);

        void onProgress(long positionMs, long durationMs);
    }

    private static final long PROGRESS_INTERVAL_MS = 250;

    private final Context context;
    private final Listener listener;
    private final AudioManager audioManager;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final AudioFocusRequest focusRequest;
    private boolean noisyReceiverRegistered;

    // 이어폰·블루투스 연결이 끊겨 출력이 스피커로 바뀌면 멈춘다. 자동 재개하지 않는다.
    private final BroadcastReceiver becomingNoisy = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent intent) {
            if (AudioManager.ACTION_AUDIO_BECOMING_NOISY.equals(intent.getAction())) pause();
        }
    };

    private MediaPlayer player;
    private State state = State.IDLE;
    private String assetPath;
    private String title;
    private float speed = 1f;
    private float volume = 1f;

    private final Runnable progressTick = new Runnable() {
        @Override
        public void run() {
            if (state != State.PLAYING || player == null) return;
            publishProgress();
            handler.postDelayed(this, PROGRESS_INTERVAL_MS);
        }
    };

    public NarrationPlayer(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.audioManager = (AudioManager) this.context.getSystemService(Context.AUDIO_SERVICE);
        AudioAttributes attributes = new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build();
        this.focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(attributes)
                .setOnAudioFocusChangeListener(change -> {
                    // 전화·다른 앱 재생 등으로 포커스를 잃으면 멈추고, 돌아와도 자동 재개하지 않는다.
                    if (change < 0) pause();
                })
                .build();
    }

    public State getState() {
        return state;
    }

    /** 지금 준비·재생 중인 해설 음원의 자산 경로. 없으면 null. */
    public String loadedAsset() {
        return assetPath;
    }

    /** 해설 파일을 준비한다. 준비가 끝나도 재생은 시작하지 않는다. title은 재생 알림에 쓴다. */
    public void load(String assetPath, String title) {
        this.assetPath = assetPath;
        this.title = title;
        releasePlayer();
        setState(State.LOADING);

        MediaPlayer mp = new MediaPlayer();
        player = mp;
        mp.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
        mp.setVolume(volume, volume);
        mp.setOnPreparedListener(p -> {
            if (player != p) return;
            setState(State.READY);
            publishProgress();
        });
        mp.setOnCompletionListener(p -> {
            if (player != p) return;
            unregisterNoisyReceiver();
            abandonFocus();
            setState(State.COMPLETED);
            publishProgress();
        });
        mp.setOnSeekCompleteListener(p -> {
            if (player == p) publishProgress();
        });
        mp.setOnErrorListener((p, what, extra) -> {
            if (player != p) return true;
            fail();
            return true;
        });
        try (AssetFileDescriptor fd = context.getAssets().openFd(assetPath)) {
            mp.setDataSource(fd.getFileDescriptor(), fd.getStartOffset(), fd.getLength());
            mp.prepareAsync();
        } catch (IOException | RuntimeException e) {
            fail();
        }
    }

    /** 실패 후 같은 파일을 다시 불러온다. */
    public void retry() {
        if (assetPath != null) load(assetPath, title);
    }

    /** 시작·이어 듣기. 처음 시작과 일시정지 후 재개 모두 사용자 동작에서만 부른다. */
    public void play() {
        if (player == null) return;
        if (state != State.READY && state != State.PAUSED && state != State.COMPLETED) return;
        if (audioManager.requestAudioFocus(focusRequest) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            return;
        }
        if (state == State.COMPLETED) {
            player.seekTo(0);
        }
        player.start();
        applySpeed();
        registerNoisyReceiver();
        setState(State.PLAYING);
        handler.post(progressTick);
    }

    /** 해설 음량(0~1). 오디오 설정의 전체 × 해설 음량. */
    public void setVolume(float volume) {
        this.volume = volume;
        if (player != null) player.setVolume(volume, volume);
    }

    /** 배경음 더킹·효과음 시점 계산용 현재 위치. */
    public long getPositionMs() {
        if (player == null) return 0;
        if (state != State.PLAYING && state != State.PAUSED && state != State.READY) return 0;
        try {
            return player.getCurrentPosition();
        } catch (IllegalStateException e) {
            return 0;
        }
    }

    public float getSpeed() {
        return speed;
    }

    /** 배속을 바꾼다. 멈춘 상태에서 적용하면 재생이 시작되므로 다음 play()까지 미룬다. */
    public void setSpeed(float speed) {
        this.speed = speed;
        if (state == State.PLAYING) applySpeed();
    }

    /** 현재 위치에서 앞뒤로 이동한다. 끝난 해설을 되감으면 일시정지 상태가 된다. */
    public void seekBy(long deltaMs) {
        if (player == null) return;
        if (state != State.READY && state != State.PLAYING
                && state != State.PAUSED && state != State.COMPLETED) return;
        long duration = player.getDuration();
        long from = state == State.COMPLETED ? duration : player.getCurrentPosition();
        long target = Math.max(0, Math.min(duration, from + deltaMs));
        if (state == State.COMPLETED) {
            if (target >= duration) return;
            setState(State.PAUSED);
        }
        player.seekTo((int) target);
    }

    /** 진행 막대를 끌어 놓은 위치로 이동한다. 끝난 해설을 앞쪽으로 옮기면 일시정지 상태가 된다. */
    public void seekTo(long positionMs) {
        if (player == null) return;
        if (state != State.READY && state != State.PLAYING
                && state != State.PAUSED && state != State.COMPLETED) return;
        long duration = player.getDuration();
        long target = Math.max(0, Math.min(duration, positionMs));
        if (state == State.COMPLETED) {
            if (target >= duration) return;
            setState(State.PAUSED);
        }
        player.seekTo((int) target);
        publishProgress();
    }

    public void pause() {
        if (state != State.PLAYING || player == null) return;
        player.pause();
        handler.removeCallbacks(progressTick);
        unregisterNoisyReceiver();
        abandonFocus();
        setState(State.PAUSED);
        publishProgress();
    }

    /** 화면을 떠날 때 재생을 정리한다. */
    public void release() {
        releasePlayer();
        setState(State.IDLE);
    }

    private void fail() {
        releasePlayer();
        setState(State.ERROR);
    }

    private void releasePlayer() {
        handler.removeCallbacks(progressTick);
        unregisterNoisyReceiver();
        abandonFocus();
        if (player != null) {
            MediaPlayer old = player;
            player = null;
            old.release();
        }
    }

    private void applySpeed() {
        try {
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
        } catch (IllegalArgumentException | IllegalStateException e) {
            // 기기가 지원하지 않는 배속이면 기존 속도를 유지한다.
        }
    }

    private void registerNoisyReceiver() {
        if (noisyReceiverRegistered) return;
        context.registerReceiver(becomingNoisy,
                new IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY));
        noisyReceiverRegistered = true;
    }

    private void unregisterNoisyReceiver() {
        if (!noisyReceiverRegistered) return;
        context.unregisterReceiver(becomingNoisy);
        noisyReceiverRegistered = false;
    }

    private void abandonFocus() {
        audioManager.abandonAudioFocusRequest(focusRequest);
    }

    private void publishProgress() {
        if (player == null) return;
        long duration = player.getDuration();
        long position = state == State.COMPLETED ? duration : player.getCurrentPosition();
        listener.onProgress(position, duration);
    }

    private void setState(State newState) {
        if (state == newState) return;
        state = newState;
        // 재생 중에만 포그라운드 서비스로 유지해 화면을 벗어나도 이어서 들리게 한다.
        if (newState == State.PLAYING) {
            NarrationPlaybackService.start(context, this, title);
        } else {
            NarrationPlaybackService.stop(context, this);
        }
        listener.onStateChanged(newState);
    }
}

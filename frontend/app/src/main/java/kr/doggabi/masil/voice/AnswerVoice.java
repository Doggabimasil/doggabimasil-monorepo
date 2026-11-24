package kr.doggabi.masil.voice;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.Locale;

/**
 * 정상·부분 답변을 음성으로 읽는다. 먼저 서버의 인물 목소리(정릉 신덕왕후, Gemini TTS)를 받아 재생하고,
 * 받을 수 없거나(로그인 전·서버 미설정·실패) 첫 음성 기한 안에 준비되지 않으면 기기 TTS로 대신 읽는다(AUDIO03).
 * 재생 조건(현장·전면 화면·현재 이야기·단일 재생) 확인은 부르는 쪽에서 한다.
 */
public final class AnswerVoice {

    /** 실제로 읽은 목소리. 기기 TTS는 인물 목소리와 다를 수 있어 화면에 알린다. */
    public enum Kind { PERSONA, DEVICE }

    public interface Listener {
        /** 메인 스레드에서 호출한다. */
        void onVoiceStarted(String utteranceId, Kind kind);

        void onVoiceFinished(String utteranceId);

        void onVoiceFailed(String utteranceId);
    }

    /** 인물 목소리 WAV를 가져오는 곳(서버 음성 API). */
    public interface PersonaSource {
        interface Callback {
            /** 메인 스레드에서 호출한다. */
            void onAudio(byte[] wav);

            void onUnavailable(String reason);
        }

        /** @return 진행 중인 요청을 취소하는 동작 */
        Runnable fetch(String siteId, String text, String language, long timeoutMs, Callback callback);
    }

    private static final AudioAttributes SPEECH = new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build();

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final PersonaSource persona;
    private final TextToSpeech tts;
    private final AudioManager audioManager;
    private final AudioFocusRequest focusRequest;
    private float speed = 1f;
    private boolean ready;
    private boolean unavailable;
    /** 지금 읽을 답변의 언어. 답변마다 정하며 기기에 그 언어 목소리가 없으면 그 답변만 글자로 남긴다. */
    private Locale speechLocale = Locale.KOREAN;
    /** 기기 TTS 초기화를 기다리는 문장. */
    private String pendingText;
    private String currentId;
    private Runnable cancelFetch;
    private MediaPlayer player;
    /** 재생 중인 인물 목소리의 시간별 크기(화면 파형용). 기기 목소리에는 없다. */
    private VoiceEnvelope envelope;
    private boolean deviceSpeaking;

    public AnswerVoice(Context context, Listener listener, PersonaSource persona) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        this.persona = persona;
        this.audioManager = this.context.getSystemService(AudioManager.class);
        this.focusRequest = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                .setAudioAttributes(SPEECH)
                .build();
        this.tts = new TextToSpeech(this.context, status -> main.post(() -> onInit(status)));
        tts.setAudioAttributes(SPEECH);
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {
                main.post(() -> {
                    if (!id.equals(currentId)) return;
                    deviceSpeaking = true;
                    listener.onVoiceStarted(id, Kind.DEVICE);
                });
            }

            @Override
            public void onDone(String id) {
                main.post(() -> {
                    if (!id.equals(currentId)) return;
                    currentId = null;
                    deviceSpeaking = false;
                    listener.onVoiceFinished(id);
                });
            }

            @Override
            public void onError(String id) {
                main.post(() -> fail(id));
            }

            @Override
            public void onError(String id, int errorCode) {
                main.post(() -> fail(id));
            }
        });
    }

    private void onInit(int status) {
        // 언어 지원 여부는 답변마다 speakNow에서 확인한다. 여기서는 엔진이 켜졌는지만 본다.
        ready = status == TextToSpeech.SUCCESS;
        unavailable = !ready;
        String text = pendingText;
        pendingText = null;
        if (text == null || currentId == null) return;
        if (ready) {
            speakNow(text, currentId);
        } else {
            fail(currentId);
        }
    }

    /** 인물 목소리를 서버에서 받을 수 있게 설정된 빌드인지. */
    public boolean hasPersonaVoice() {
        return persona != null;
    }

    /** 음성을 준비하거나 읽는 중인지. */
    public boolean isActive() {
        return currentId != null;
    }

    /**
     * 이전 음성을 끊고 새 답변을 읽는다.
     *
     * @param personaTimeoutMs 인물 목소리를 기다릴 시간. 0 이하면 바로 기기 TTS로 읽는다.
     */
    public void speak(String siteId, String text, String utteranceId, long personaTimeoutMs) {
        speak(siteId, text, utteranceId, personaTimeoutMs, null);
    }

    /** language는 답변 언어(en·zh-CN, 한국어는 null). 인물 목소리 요청과 기기 목소리의 언어를 함께 정한다. */
    public void speak(String siteId, String text, String utteranceId, long personaTimeoutMs, String language) {
        stop();
        currentId = utteranceId;
        speechLocale = kr.doggabi.masil.auth.AppLanguage.ofAnswer(language).speechLocale();
        if (persona == null || personaTimeoutMs <= 0) {
            speakDevice(text, utteranceId);
            return;
        }
        cancelFetch = persona.fetch(siteId, text, language, personaTimeoutMs, new PersonaSource.Callback() {
            @Override
            public void onAudio(byte[] wav) {
                if (!utteranceId.equals(currentId)) return;
                cancelFetch = null;
                playPersona(wav, text, utteranceId);
            }

            @Override
            public void onUnavailable(String reason) {
                if (!utteranceId.equals(currentId)) return;
                cancelFetch = null;
                speakDevice(text, utteranceId);
            }
        });
    }

    /** 미리 만든 인물 목소리 음원을 재생한다. 재생하지 못하면 기기 목소리로 같은 문장을 읽는다. */
    public void playRecorded(byte[] wav, String text, String utteranceId) {
        stop();
        currentId = utteranceId;
        playPersona(wav, text, utteranceId);
    }

    private void playPersona(byte[] wav, String text, String id) {
        File file = new File(context.getCacheDir(), "answer_voice.wav");
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(wav);
        } catch (IOException e) {
            speakDevice(text, id);
            return;
        }
        MediaPlayer mp = new MediaPlayer();
        player = mp;
        envelope = VoiceEnvelope.of(wav);
        if (envelope == null) {
            // OGG/Opus(추천 답 음성)는 기기 디코더로 풀어 크기를 구한다. 다 풀기 전에는 파형이 기본 움직임을 쓴다.
            new Thread(() -> {
                VoiceEnvelope decoded = VoiceEnvelope.decode(file);
                main.post(() -> { if (player == mp && id.equals(currentId)) envelope = decoded; });
            }, "answer-voice-envelope").start();
        }
        mp.setAudioAttributes(SPEECH);
        mp.setOnPreparedListener(p -> {
            if (player != p || !id.equals(currentId)) return;
            audioManager.requestAudioFocus(focusRequest);
            p.start();
            p.setPlaybackParams(p.getPlaybackParams().setSpeed(speed));
            listener.onVoiceStarted(id, Kind.PERSONA);
        });
        mp.setOnCompletionListener(p -> {
            if (player != p) return;
            releasePlayer();
            if (!id.equals(currentId)) return;
            currentId = null;
            listener.onVoiceFinished(id);
        });
        mp.setOnErrorListener((p, what, extra) -> {
            if (player != p) return true;
            releasePlayer();
            if (id.equals(currentId)) speakDevice(text, id); // 받은 음원을 재생하지 못하면 기기 목소리로
            return true;
        });
        try {
            mp.setDataSource(file.getPath());
            mp.prepareAsync();
        } catch (IOException | RuntimeException e) {
            releasePlayer();
            speakDevice(text, id);
        }
    }

    private void speakDevice(String text, String id) {
        if (unavailable) {
            fail(id);
        } else if (!ready) {
            pendingText = text;
        } else {
            speakNow(text, id);
        }
    }

    public void setSpeed(float value) {
        speed = Math.max(.8f, Math.min(1.2f, value));
        tts.setSpeechRate(speed);
        if (player != null && player.isPlaying()) {
            player.setPlaybackParams(player.getPlaybackParams().setSpeed(speed));
        }
    }

    private void speakNow(String text, String id) {
        int lang = tts.setLanguage(speechLocale);
        if (lang == TextToSpeech.LANG_MISSING_DATA || lang == TextToSpeech.LANG_NOT_SUPPORTED) {
            fail(id);
            return;
        }
        tts.setSpeechRate(speed);
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), id) != TextToSpeech.SUCCESS) {
            fail(id);
        }
    }

    /** 준비·재생 중인 음성을 버린다. 늦게 도착하는 서버 음성·진행 알림도 무시한다. */
    public void stop() {
        String id = currentId;
        currentId = null;
        pendingText = null;
        deviceSpeaking = false;
        if (cancelFetch != null) {
            cancelFetch.run();
            cancelFetch = null;
        }
        releasePlayer();
        tts.stop();
        if (id != null) listener.onVoiceFinished(id);
    }

    public void release() {
        stop();
        tts.shutdown();
    }

    /**
     * 지금 나오는 목소리의 크기(0~1). 화면의 파형이 소리에 맞춰 움직이도록 매 화면 프레임마다 읽는다.
     * 기기 목소리처럼 크기를 알 수 없는 소리는 -1, 나오는 소리가 없으면 0.
     */
    public float level() {
        MediaPlayer p = player;
        if (p != null) {
            try {
                if (!p.isPlaying()) return 0f;
                return envelope == null ? -1f : envelope.at(p.getCurrentPosition());
            } catch (IllegalStateException released) {
                return 0f;
            }
        }
        return deviceSpeaking ? -1f : 0f;
    }

    private void releasePlayer() {
        envelope = null;
        if (player == null) return;
        MediaPlayer old = player;
        player = null;
        old.release();
        audioManager.abandonAudioFocusRequest(focusRequest);
    }

    private void fail(String id) {
        if (!id.equals(currentId)) return;
        currentId = null;
        deviceSpeaking = false;
        listener.onVoiceFailed(id);
    }
}

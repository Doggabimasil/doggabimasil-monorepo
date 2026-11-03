package kr.doggabi.masil.voice;

import android.content.Context;
import android.media.AudioAttributes;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/**
 * 정상·부분 답변을 기기 TTS(한국어)로 읽는다.
 * 서버 음성 합성(Gemini TTS·인물 목소리) API가 아직 없어 현재는 기기 TTS만 사용한다.
 * 재생 조건(현장·전면 화면·현재 이야기·단일 재생) 확인은 부르는 쪽에서 한다.
 */
public final class AnswerVoice {

    public interface Listener {
        /** 메인 스레드에서 호출한다. */
        void onVoiceStarted(String utteranceId);

        void onVoiceFinished(String utteranceId);

        void onVoiceFailed(String utteranceId);
    }

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final TextToSpeech tts;
    private boolean ready;
    private boolean unavailable;
    private String pendingText;
    private String pendingId;
    private String currentId;

    public AnswerVoice(Context context, Listener listener) {
        this.listener = listener;
        this.tts = new TextToSpeech(context.getApplicationContext(), status -> main.post(() -> onInit(status)));
        tts.setAudioAttributes(new AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build());
        tts.setOnUtteranceProgressListener(new UtteranceProgressListener() {
            @Override
            public void onStart(String id) {
                main.post(() -> {
                    if (id.equals(currentId)) listener.onVoiceStarted(id);
                });
            }

            @Override
            public void onDone(String id) {
                main.post(() -> {
                    if (!id.equals(currentId)) return;
                    currentId = null;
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
        if (status == TextToSpeech.SUCCESS) {
            int lang = tts.setLanguage(Locale.KOREAN);
            ready = lang != TextToSpeech.LANG_MISSING_DATA && lang != TextToSpeech.LANG_NOT_SUPPORTED;
        }
        unavailable = !ready;
        String text = pendingText;
        String id = pendingId;
        pendingText = null;
        pendingId = null;
        if (id == null) return;
        if (ready) {
            speakNow(text, id);
        } else {
            currentId = id;
            fail(id);
        }
    }

    public boolean isSpeaking() {
        return currentId != null;
    }

    /** 이전 음성을 끊고 새 답변을 읽는다. */
    public void speak(String text, String utteranceId) {
        stop();
        if (unavailable) {
            currentId = utteranceId;
            fail(utteranceId);
        } else if (!ready) {
            pendingText = text;
            pendingId = utteranceId;
        } else {
            speakNow(text, utteranceId);
        }
    }

    private void speakNow(String text, String utteranceId) {
        currentId = utteranceId;
        if (tts.speak(text, TextToSpeech.QUEUE_FLUSH, new Bundle(), utteranceId) != TextToSpeech.SUCCESS) {
            fail(utteranceId);
        }
    }

    /** 재생 중이거나 준비 중인 음성을 버린다. 늦게 오는 진행 알림도 무시한다. */
    public void stop() {
        pendingText = null;
        pendingId = null;
        String id = currentId;
        currentId = null;
        tts.stop();
        if (id != null) listener.onVoiceFinished(id);
    }

    public void release() {
        stop();
        tts.shutdown();
    }

    private void fail(String id) {
        if (!id.equals(currentId)) return;
        currentId = null;
        listener.onVoiceFailed(id);
    }
}

package kr.doggabi.masil.voice;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.google.firebase.auth.FirebaseUser;

import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

import kr.doggabi.masil.auth.AuthSession;

/**
 * 로그인한 사용자의 Firebase ID 토큰으로 서버 음성 API를 불러 인물 목소리 WAV를 가져온다.
 * 로그인 전·서버 미설정·실패·시간 초과는 onUnavailable로 알려 기기 목소리로 대신하게 한다.
 */
public final class ServerPersonaVoice implements AnswerVoice.PersonaSource {

    private final Context context;
    private final VoiceApi api;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    private ServerPersonaVoice(Context context, VoiceApi api) {
        this.context = context.getApplicationContext();
        this.api = api;
    }

    /** VOICE_API_BASE_URL이 설정된 빌드에서만 만든다. 아니면 null(기기 목소리만 사용). */
    public static ServerPersonaVoice create(Context context) {
        VoiceApi api = VoiceApi.fromBuildConfig();
        return api == null ? null : new ServerPersonaVoice(context, api);
    }

    @Override
    public Runnable fetch(String siteId, String text, String language, long timeoutMs, Callback callback) {
        AtomicBoolean cancelled = new AtomicBoolean();
        AtomicBoolean delivered = new AtomicBoolean();
        Runnable timeout = () -> {
            if (!cancelled.get() && delivered.compareAndSet(false, true)) {
                cancelled.set(true);
                api.cancel();
                callback.onUnavailable("TIMEOUT");
            }
        };
        main.postDelayed(timeout, Math.max(1, timeoutMs));
        long deadline = SystemClock.elapsedRealtime() + timeoutMs;
        FirebaseUser user = AuthSession.currentUser(context);
        if (user == null) {
            main.post(() -> {
                if (!cancelled.get() && delivered.compareAndSet(false, true)) {
                    main.removeCallbacks(timeout);
                    callback.onUnavailable("SIGNED_OUT");
                }
            });
            return () -> { cancelled.set(true); main.removeCallbacks(timeout); };
        }
        user.getIdToken(false).addOnCompleteListener(task -> {
            if (cancelled.get() || delivered.get()) return;
            String token = task.isSuccessful() && task.getResult() != null ? task.getResult().getToken() : null;
            if (token == null) {
                if (delivered.compareAndSet(false, true)) {
                    main.removeCallbacks(timeout);
                    callback.onUnavailable("TOKEN_UNAVAILABLE");
                }
                return;
            }
            executor.execute(() -> {
                if (cancelled.get() || delivered.get()) return;
                long remaining = deadline - SystemClock.elapsedRealtime();
                byte[] wav = null;
                String failure = null;
                if (remaining <= 0) {
                    failure = "TIMEOUT";
                } else {
                    try {
                        wav = api.speech(token, siteId, text, language, remaining);
                    } catch (VoiceApi.Failure e) {
                        failure = e.code;
                    } catch (IOException e) {
                        failure = "NETWORK";
                    }
                }
                byte[] audio = wav;
                String reason = failure;
                main.post(() -> {
                    if (cancelled.get() || delivered.get()) return;
                    if (!delivered.compareAndSet(false, true)) return;
                    main.removeCallbacks(timeout);
                    if (audio != null) callback.onAudio(audio);
                    else callback.onUnavailable(reason);
                });
            });
        });
        return () -> {
            cancelled.set(true);
            main.removeCallbacks(timeout);
            api.cancel();
        };
    }
}

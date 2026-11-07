package kr.doggabi.masil.collection;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseUser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kr.doggabi.masil.BuildConfig;

/**
 * 도감 · 요약 미리보기 HTTP 공통 처리 (MemberApi와 같은 방식).
 * 요청마다 Firebase ID 토큰을 Bearer로 보내고, 로그에 토큰 · 본문을 남기지 않으며, 결과는 메인 스레드에서 전달한다.
 */
final class CollectionHttp {

    private static final String TAG = "CollectionHttp";
    private static final int CONNECT_TIMEOUT_MS = 4_000;
    private static final int READ_TIMEOUT_MS = 8_000;

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    /** HTTP 응답 그대로. status 0 = 연결 실패 · 토큰 실패(결과를 모름). */
    static final class Raw {
        final int status;
        final String body;

        Raw(int status, String body) {
            this.status = status;
            this.body = body;
        }

        boolean success() {
            return status >= 200 && status < 300;
        }

        boolean unknown() {
            return status == 0;
        }
    }

    interface Callback {
        void onRaw(Raw raw);
    }

    private CollectionHttp() {
    }

    static boolean configured() {
        return !BuildConfig.API_BASE_URL.isEmpty();
    }

    static void send(FirebaseUser user, String method, String path, @Nullable String json, Callback callback) {
        user.getIdToken(false).addOnCompleteListener(task -> {
            if (!task.isSuccessful() || task.getResult() == null || task.getResult().getToken() == null) {
                callback.onRaw(new Raw(0, ""));
                return;
            }
            String token = task.getResult().getToken();
            executor.execute(() -> {
                Raw raw;
                try {
                    raw = request(method, path, token, json);
                } catch (IOException e) {
                    Log.w(TAG, "request failed: " + e.getClass().getSimpleName());
                    raw = new Raw(0, "");
                }
                Raw delivered = raw;
                main.post(() -> callback.onRaw(delivered));
            });
        });
    }

    private static Raw request(String method, String path, String token, @Nullable String json) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(BuildConfig.API_BASE_URL + path).openConnection();
        try {
            connection.setRequestMethod(method);
            connection.setInstanceFollowRedirects(false); // 인증 헤더가 다른 주소로 가지 않게 한다.
            connection.setConnectTimeout(CONNECT_TIMEOUT_MS);
            connection.setReadTimeout(READ_TIMEOUT_MS);
            connection.setRequestProperty("Authorization", "Bearer " + token);
            connection.setRequestProperty("Accept", "application/json");
            if (json != null) {
                byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = connection.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int code = connection.getResponseCode();
            InputStream stream = code >= 400 ? connection.getErrorStream() : connection.getInputStream();
            return new Raw(code, stream == null ? "" : readAll(stream));
        } finally {
            connection.disconnect();
        }
    }

    private static String readAll(InputStream stream) throws IOException {
        try (InputStream in = stream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) != -1) {
                out.write(buffer, 0, n);
            }
            return out.toString(StandardCharsets.UTF_8.name());
        }
    }
}

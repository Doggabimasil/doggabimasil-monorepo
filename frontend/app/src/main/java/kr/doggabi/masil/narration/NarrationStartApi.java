package kr.doggabi.masil.narration;

import android.content.Context;
import android.util.Log;

import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.chat.QuestionEndpoint;

/**
 * 해설 시작 횟수를 서버에 더한다(장소·이야기·날짜별 합계). 로그인 토큰·기기 ID·위치를 보내지 않아
 * 서버는 누가 어디에 있었는지 알 수 없다. 실패해도 재생에는 영향이 없다.
 */
final class NarrationStartApi {
    private static final String TAG = "NarrationStartApi";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private NarrationStartApi() { }

    static boolean isConfigured() {
        return QuestionEndpoint.allowed(BuildConfig.API_BASE_URL, BuildConfig.DEBUG);
    }

    static void record(String siteId, String storyId) {
        if (!isConfigured()) return;
        EXECUTOR.execute(() -> send(siteId, storyId));
    }

    private static void send(String siteId, String storyId) {
        try {
            JSONObject body = new JSONObject();
            body.put("siteId", siteId);
            body.put("storyId", storyId);
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            String endpoint = BuildConfig.API_BASE_URL.replaceAll("/+$", "") + "/api/v1/narration-starts";
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(endpoint).openConnection();
                connection.setRequestMethod("POST");
                connection.setConnectTimeout(4_000);
                connection.setReadTimeout(5_000);
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                connection.setFixedLengthStreamingMode(payload.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(payload); }
                int status = connection.getResponseCode();
                if (status != HttpURLConnection.HTTP_NO_CONTENT) Log.w(TAG, "start count rejected with HTTP " + status);
            } finally {
                if (connection != null) connection.disconnect();
            }
        } catch (IOException | org.json.JSONException failure) {
            Log.w(TAG, "start count unavailable: " + failure.getClass().getSimpleName());
        }
    }
}

package kr.doggabi.masil.narration;

import android.content.Context;
import android.util.Log;

import com.google.android.gms.tasks.Tasks;
import com.google.firebase.auth.FirebaseAuth;
import com.google.firebase.auth.FirebaseUser;

import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.chat.QuestionEndpoint;

/** Records playback starts for signed-in members. This request never includes device location. */
final class NarrationStartApi {
    private static final String TAG = "NarrationStartApi";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();

    private NarrationStartApi() { }

    static boolean isConfigured() {
        return QuestionEndpoint.allowed(BuildConfig.API_BASE_URL, BuildConfig.DEBUG);
    }

    static void record(Context context, FirebaseUser user, String siteId, String storyId, String eventId) {
        if (user == null || user.isAnonymous() || !isConfigured()) return;
        Context app = context.getApplicationContext();
        EXECUTOR.execute(() -> send(app, user, siteId, storyId, eventId));
    }

    private static void send(Context context, FirebaseUser user, String siteId, String storyId, String eventId) {
        try {
            String token = Tasks.await(user.getIdToken(false), 5, TimeUnit.SECONDS).getToken();
            FirebaseUser current = FirebaseAuth.getInstance().getCurrentUser();
            if (token == null || token.isBlank() || current == null
                    || !user.getUid().equals(current.getUid()) || current.isAnonymous()) return;

            JSONObject body = new JSONObject();
            body.put("eventId", eventId);
            body.put("siteId", siteId);
            body.put("storyId", storyId);
            byte[] payload = body.toString().getBytes(StandardCharsets.UTF_8);
            String endpoint = BuildConfig.API_BASE_URL.replaceAll("/+$", "") + "/api/v1/narration-starts";

            for (int attempt = 0; attempt < 2; attempt++) {
                HttpURLConnection connection = null;
                try {
                    connection = (HttpURLConnection) new URL(endpoint).openConnection();
                    connection.setRequestMethod("POST");
                    connection.setConnectTimeout(4_000);
                    connection.setReadTimeout(5_000);
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Authorization", "Bearer " + token);
                    connection.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                    connection.setFixedLengthStreamingMode(payload.length);
                    try (OutputStream out = connection.getOutputStream()) { out.write(payload); }
                    int status = connection.getResponseCode();
                    if (status == HttpURLConnection.HTTP_CREATED || status == HttpURLConnection.HTTP_OK) return;
                    if (status < 500 || attempt == 1) {
                        Log.w(TAG, "start record rejected with HTTP " + status);
                        return;
                    }
                } catch (IOException failure) {
                    if (attempt == 1) Log.w(TAG, "start record unavailable: " + failure.getClass().getSimpleName());
                } finally {
                    if (connection != null) connection.disconnect();
                }
            }
        } catch (Exception failure) {
            Log.w(TAG, "start record could not prepare authentication");
        }
    }
}

package kr.doggabi.masil.auth;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

import kr.doggabi.masil.BuildConfig;

final class SignupEmailApi {
    static final String PATH = "/api/v1/signup/email-verification/";
    private static final Executor IO = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    interface Callback {
        void complete(int status, JSONObject result);
    }

    private SignupEmailApi() {}

    static void send(String email, Callback callback) {
        post("send", json("email", email), callback);
    }

    static void confirm(String challenge, String code, Callback callback) {
        post("confirm", json("challengeId", challenge, "code", code), callback);
    }

    static String json(String... entries) {
        try {
            JSONObject object = new JSONObject();
            for (int i = 0; i < entries.length; i += 2) object.put(entries[i], entries[i + 1]);
            return object.toString();
        } catch (JSONException e) {
            throw new IllegalArgumentException("Invalid signup request", e);
        }
    }

    private static void post(String action, String body, Callback callback) {
        IO.execute(() -> {
            try {
                URL url = new URL(BuildConfig.API_BASE_URL + PATH + action);
                if (!"https".equals(url.getProtocol())) {
                    MAIN.post(() -> callback.complete(0, null));
                    return;
                }
                HttpURLConnection connection = (HttpURLConnection) url.openConnection();
                try {
                    connection.setInstanceFollowRedirects(false);
                    connection.setRequestMethod("POST");
                    connection.setConnectTimeout(5000);
                    connection.setReadTimeout(18000);
                    connection.setRequestProperty("Content-Type", "application/json");
                    connection.setDoOutput(true);
                    byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                    connection.setFixedLengthStreamingMode(bytes.length);
                    try (OutputStream output = connection.getOutputStream()) {
                        output.write(bytes);
                    }
                    int status = connection.getResponseCode();
                    if (status != 200) {
                        MAIN.post(() -> callback.complete(status, null));
                        return;
                    }
                    try (InputStream input = connection.getInputStream()) {
                        JSONObject result = new JSONObject(new String(input.readAllBytes(), StandardCharsets.UTF_8));
                        MAIN.post(() -> callback.complete(status, result));
                    }
                } finally {
                    connection.disconnect();
                }
            } catch (IOException | JSONException e) {
                MAIN.post(() -> callback.complete(0, null));
            }
        });
    }
}

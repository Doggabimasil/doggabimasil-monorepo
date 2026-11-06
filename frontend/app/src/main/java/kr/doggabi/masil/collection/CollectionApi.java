package kr.doggabi.masil.collection;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseUser;

import org.json.JSONException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UnsupportedEncodingException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import kr.doggabi.masil.BuildConfig;
import kr.doggabi.masil.collection.CollectionModels.Detail;
import kr.doggabi.masil.collection.CollectionModels.Listing;
import kr.doggabi.masil.collection.CollectionModels.Saved;

/**
 * 서버 도감 API (GET /api/v1/collection · GET /api/v1/collection/{storyId} · POST /api/v1/collection/saves).
 * MemberApi와 같은 방식: 요청마다 Firebase ID 토큰을 Bearer로 보내고, 로그에 토큰·본문을 남기지 않으며,
 * 결과는 메인 스레드에서 전달한다.
 */
public final class CollectionApi {

    private static final String TAG = "CollectionApi";
    private static final String PATH = "/api/v1/collection";
    private static final int CONNECT_TIMEOUT_MS = 4_000;
    private static final int READ_TIMEOUT_MS = 6_000;

    private static final ExecutorService executor = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());

    public enum Outcome {
        OK,
        /** 저장: 이번에 새로 모음 → 획득 팝업 */
        CREATED,
        /** 저장: 이미 모은 이야기 → 팝업 없음 */
        ALREADY_COLLECTED,
        /** 토큰 없음·만료 → 로그인 필요 */
        LOGIN_REQUIRED,
        REGISTRATION_REQUIRED,
        EMAIL_NOT_VERIFIED,
        ACCOUNT_DELETING,
        /** 모으지 않았거나 없는 이야기 */
        NOT_FOUND,
        /** 처음 저장인데 고유 청취율 80% 미만 */
        NOT_ELIGIBLE,
        NETWORK,
        SERVER_ERROR,
        /** 서버 주소가 없는 빌드 */
        NOT_CONFIGURED
    }

    public static final class Response<T> {
        public final Outcome outcome;
        @Nullable public final T value;

        Response(Outcome outcome, @Nullable T value) {
            this.outcome = outcome;
            this.value = value;
        }

        public boolean ok() {
            return value != null && (outcome == Outcome.OK || outcome == Outcome.CREATED
                    || outcome == Outcome.ALREADY_COLLECTED);
        }
    }

    public interface Callback<T> {
        void onResult(Response<T> response);
    }

    private interface Parser<T> {
        T parse(String body) throws JSONException;
    }

    private CollectionApi() {
    }

    public static void list(FirebaseUser user, Callback<Listing> callback) {
        call(user, callback, "GET", PATH, null, CollectionJson::listing);
    }

    public static void detail(FirebaseUser user, String storyId, Callback<Detail> callback) {
        call(user, callback, "GET", PATH + "/" + encode(storyId), null, CollectionJson::detail);
    }

    /**
     * 이야기만 저장. 사용자가 「도감에 담기」를 눌렀을 때만 부른다.
     * 같은 이야기를 다시 보내도 서버는 수집 1개·처음 획득일을 유지한다.
     */
    public static void save(FirebaseUser user, String storyId, ListeningTracker listening, Callback<Saved> callback) {
        String body;
        try {
            body = CollectionJson.saveBody(UUID.randomUUID().toString(), storyId,
                    listening.durationMs(), listening.segments());
        } catch (JSONException e) {
            callback.onResult(new Response<>(Outcome.SERVER_ERROR, null));
            return;
        }
        call(user, callback, "POST", PATH + "/saves", body, CollectionJson::saved);
    }

    private static <T> void call(FirebaseUser user, Callback<T> callback, String method, String path,
                                 @Nullable String json, Parser<T> parser) {
        if (BuildConfig.API_BASE_URL.isEmpty()) {
            callback.onResult(new Response<>(Outcome.NOT_CONFIGURED, null));
            return;
        }
        user.getIdToken(false).addOnCompleteListener(task -> {
            if (!task.isSuccessful() || task.getResult() == null || task.getResult().getToken() == null) {
                callback.onResult(new Response<>(Outcome.NETWORK, null));
                return;
            }
            String token = task.getResult().getToken();
            executor.execute(() -> {
                Response<T> result;
                try {
                    result = request(method, path, token, json, parser);
                } catch (IOException e) {
                    Log.w(TAG, "collection request failed: " + e.getClass().getSimpleName());
                    result = new Response<>(Outcome.NETWORK, null);
                }
                Response<T> delivered = result;
                main.post(() -> callback.onResult(delivered));
            });
        });
    }

    private static <T> Response<T> request(String method, String path, String token, @Nullable String json,
                                           Parser<T> parser) throws IOException {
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
            String body = stream == null ? "" : readAll(stream);
            if (code >= 200 && code < 300) {
                try {
                    T value = parser.parse(body);
                    Outcome outcome = Outcome.OK;
                    if (value instanceof Saved) {
                        outcome = ((Saved) value).created() ? Outcome.CREATED : Outcome.ALREADY_COLLECTED;
                    }
                    return new Response<>(outcome, value);
                } catch (JSONException e) {
                    Log.w(TAG, "unexpected collection response");
                    return new Response<>(Outcome.SERVER_ERROR, null);
                }
            }
            return new Response<>(CollectionJson.outcomeForError(code, body), null);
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

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}

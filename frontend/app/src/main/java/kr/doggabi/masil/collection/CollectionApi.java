package kr.doggabi.masil.collection;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseUser;

import org.json.JSONException;

import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;

import kr.doggabi.masil.collection.CollectionModels.Detail;
import kr.doggabi.masil.collection.CollectionModels.Listing;
import kr.doggabi.masil.collection.CollectionModels.Saved;

/**
 * 서버 도감 API (GET /api/v1/collection · GET /api/v1/collection/{storyId} · POST /api/v1/collection/saves).
 * 결과는 메인 스레드에서 전달한다 (CollectionHttp).
 */
public final class CollectionApi {

    private static final String TAG = "CollectionApi";
    private static final String PATH = "/api/v1/collection";

    public enum Outcome {
        OK,
        /** 저장: 이번에 새로 모음 → 획득 팝업 */
        CREATED,
        /** 저장: 이미 모은 이야기 → 팝업 없음 (요약만 저장 · 교체됐을 수 있음) */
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
        /** 이미 저장한 요약이 있음 → 「바꿀까요?」 */
        REPLACE_CONFIRM_REQUIRED,
        /** 요약 미리보기 만료 · 신고 · 세션 종료 → 이야기만 저장 또는 새로 만들기 */
        PREVIEW_INVALID,
        /** 같은 요청 ID로 다른 내용 (앱 실수) */
        REQUEST_ID_REUSED,
        /** 응답을 받지 못함 → 결과를 모르므로 같은 요청으로 다시 확인 */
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

        /** 저장 결과를 모름 (연결 실패 · 5xx). 같은 SaveAttempt로 다시 보내야 한다. */
        public boolean unknown() {
            return outcome == Outcome.NETWORK || outcome == Outcome.SERVER_ERROR;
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

    /** 저장 요청 하나를 보낸다. 재시도 · 두 번 탭은 같은 attempt를 다시 넘긴다 (CollectionSaver). */
    static void save(FirebaseUser user, SaveAttempt attempt, Callback<Saved> callback) {
        String body;
        try {
            body = CollectionJson.saveBody(attempt);
        } catch (JSONException e) {
            callback.onResult(new Response<>(Outcome.SERVER_ERROR, null));
            return;
        }
        call(user, callback, "POST", PATH + "/saves", body, CollectionJson::saved);
    }

    private static <T> void call(FirebaseUser user, Callback<T> callback, String method, String path,
                                 @Nullable String json, Parser<T> parser) {
        if (!CollectionHttp.configured()) {
            callback.onResult(new Response<>(Outcome.NOT_CONFIGURED, null));
            return;
        }
        CollectionHttp.send(user, method, path, json, raw -> callback.onResult(toResponse(raw, parser)));
    }

    private static <T> Response<T> toResponse(CollectionHttp.Raw raw, Parser<T> parser) {
        if (raw.unknown()) return new Response<>(Outcome.NETWORK, null);
        if (!raw.success()) return new Response<>(CollectionJson.outcomeForError(raw.status, raw.body), null);
        try {
            T value = parser.parse(raw.body);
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

    private static String encode(String value) {
        try {
            return URLEncoder.encode(value, "UTF-8").replace("+", "%20");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }
}

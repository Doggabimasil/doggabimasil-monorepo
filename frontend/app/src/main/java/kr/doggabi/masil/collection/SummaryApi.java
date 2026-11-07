package kr.doggabi.masil.collection;

import android.util.Log;

import androidx.annotation.Nullable;

import com.google.firebase.auth.FirebaseUser;

import org.json.JSONException;

import kr.doggabi.masil.collection.CollectionModels.SummaryPreview;

/**
 * 대화 요약 미리보기 (POST /api/v1/ai/summary-previews · 민섭 AI_SUMMARY_REPORT_API.md).
 * 사용자가 「대화 요약도 남기기」를 고르거나 「요약 새로 만들기」를 누를 때만 부른다 (자동 생성 · 자동 재생성 없음).
 * 생성 성공은 회원별 하루 5회로 세므로, 통신 실패 뒤 「다시 시도」는 같은 clientRequestId로 보낸다.
 */
final class SummaryApi {

    private static final String TAG = "SummaryApi";

    enum Kind {
        /** 요약할 수 있는 검증 답변이 없음 · 다른 계정의 대화 → 요약 선택 끄기 */
        NO_ANSWERS,
        /** 질문 답변을 만드는 중 → 끝난 뒤 다시 고르기 */
        BUSY,
        /** 미리보기 만료 · 신고 · 세션 종료 → 버리고 새로 만들기 또는 이야기만 */
        INVALID,
        /** 하루 5회 · 분당 한도 */
        LIMITED,
        LOGIN_REQUIRED,
        /** AI 콘텐츠가 준비되지 않은 이야기 */
        NOT_READY,
        /** 결과를 모름 → 같은 요청 ID로 다시 시도 */
        NETWORK,
        SERVER_ERROR,
        NOT_CONFIGURED
    }

    static final class Failure {
        final Kind kind;
        @Nullable final String retryAt;

        Failure(Kind kind, @Nullable String retryAt) {
            this.kind = kind;
            this.retryAt = retryAt;
        }
    }

    interface Callback {
        void onPreview(@Nullable SummaryPreview preview, @Nullable Failure failure);
    }

    private SummaryApi() {
    }

    static void create(FirebaseUser user, String clientRequestId, SummaryContext context, Callback callback) {
        if (!CollectionHttp.configured()) {
            callback.onPreview(null, new Failure(Kind.NOT_CONFIGURED, null));
            return;
        }
        String body;
        try {
            body = CollectionJson.previewBody(clientRequestId, context);
        } catch (JSONException e) {
            callback.onPreview(null, new Failure(Kind.SERVER_ERROR, null));
            return;
        }
        CollectionHttp.send(user, "POST", "/api/v1/ai/summary-previews", body,
                raw -> parse(raw, context, callback));
    }

    /** Validate a cached preview without another generation or summary charge. */
    static void get(FirebaseUser user, String previewId, SummaryContext context, Callback callback) {
        if (!CollectionHttp.configured()) {
            callback.onPreview(null, new Failure(Kind.NOT_CONFIGURED, null));
            return;
        }
        // IDs were parsed as canonical UUIDs, not arbitrary URL segments.
        try { java.util.UUID.fromString(previewId); }
        catch (RuntimeException invalid) { callback.onPreview(null, new Failure(Kind.INVALID, null)); return; }
        CollectionHttp.send(user, "GET", "/api/v1/ai/summary-previews/" + previewId, null,
                raw -> parse(raw, context, callback));
    }

    private static void parse(CollectionHttp.Raw raw, SummaryContext context, Callback callback) {
        if (raw.unknown()) {
            callback.onPreview(null, new Failure(Kind.NETWORK, null));
        } else if (raw.success()) {
            try {
                SummaryPreview preview = CollectionJson.preview(raw.body);
                if (!context.storyId.equals(preview.storyId)) {
                    callback.onPreview(null, new Failure(Kind.INVALID, null));
                } else {
                    callback.onPreview(preview, null);
                }
            } catch (JSONException e) {
                Log.w(TAG, "unexpected preview response");
                callback.onPreview(null, new Failure(Kind.SERVER_ERROR, null));
            }
        } else {
            callback.onPreview(null, CollectionJson.previewFailure(raw.status, raw.body));
        }
    }
}

package kr.doggabi.masil.collection;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import kr.doggabi.masil.collection.CollectionModels.Detail;
import kr.doggabi.masil.collection.CollectionModels.Listing;
import kr.doggabi.masil.collection.CollectionModels.PreviewSource;
import kr.doggabi.masil.collection.CollectionModels.Saved;
import kr.doggabi.masil.collection.CollectionModels.SummaryPreview;
import kr.doggabi.masil.collection.CollectionModels.Slot;
import kr.doggabi.masil.collection.CollectionModels.Source;

/** 도감 API JSON 변환. 네트워크와 분리해 단위 테스트로 확인한다. */
final class CollectionJson {

    private CollectionJson() {
    }

    static Listing listing(String body) throws JSONException {
        JSONObject root = new JSONObject(body);
        JSONArray array = root.getJSONArray("slots");
        List<Slot> slots = new ArrayList<>();
        for (int i = 0; i < array.length(); i++) {
            JSONObject s = array.getJSONObject(i);
            slots.add(new Slot(s.getString("siteId"), s.getString("siteName"), s.getString("persona"),
                    s.getString("storyId"), s.getString("storyTitle"), s.getBoolean("collected"),
                    str(s, "acquiredAt"), !s.isNull("summary")));
        }
        return new Listing(root.getInt("collectedCount"), root.getInt("totalCount"), slots);
    }

    static Detail detail(String body) throws JSONException {
        JSONObject d = new JSONObject(body);
        String summaryText = null;
        List<Source> sources = new ArrayList<>();
        if (!d.isNull("summary")) {
            JSONObject summary = d.getJSONObject("summary");
            summaryText = str(summary, "text");
            sources = sources(summary.optJSONArray("sources"));
        }
        return new Detail(d.getString("siteId"), d.getString("siteName"), d.getString("persona"),
                d.getString("storyId"), d.getString("storyTitle"), d.getString("acquiredAt"), summaryText, sources,
                sources(d.optJSONArray("storySources")));
    }

    private static List<Source> sources(@Nullable JSONArray array) throws JSONException {
        List<Source> sources = new ArrayList<>();
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject s = array.getJSONObject(i);
                sources.add(new Source(s.getString("sourceId"), str(s, "title"), str(s, "url")));
            }
        }
        return sources;
    }

    static Saved saved(String body) throws JSONException {
        JSONObject s = new JSONObject(body);
        String summary = s.isNull("summary") ? Saved.SUMMARY_NONE : s.optString("summary", Saved.SUMMARY_NONE);
        return new Saved(s.getString("result"), s.getString("storyId"), s.getString("siteId"),
                s.getString("acquiredAt"), summary, s.optBoolean("replayed", false));
    }

    /**
     * 저장 요청 본문. 재시도는 같은 SaveAttempt로 만들어 saveRequestId와 내용이 그대로다.
     * 요약 저장도 본문 · 출처는 보내지 않고 서버 미리보기 ID만 보낸다.
     *
     * @param segments 실제로 재생된 [시작ms, 끝ms] 목록 (ListeningTracker.segments의 저장 시점 복사본)
     */
    static String saveBody(SaveAttempt attempt) throws JSONException {
        JSONArray list = new JSONArray();
        for (long[] s : attempt.segments) {
            list.put(new JSONArray().put(s[0]).put(s[1]));
        }
        JSONObject body = new JSONObject()
                .put("saveRequestId", attempt.saveRequestId)
                .put("storyId", attempt.storyId)
                .put("mode", attempt.mode)
                .put("listening", new JSONObject().put("durationMs", attempt.durationMs).put("segments", list));
        if (attempt.previewId != null) {
            body.put("summaryPreviewId", attempt.previewId);
            body.put("replaceConfirmed", attempt.replaceConfirmed);
        }
        return body.toString();
    }

    /** 오류 응답 {code, …}의 code와 HTTP 상태로 앱 처리 방법을 고른다. */
    static CollectionApi.Outcome outcomeForError(int httpStatus, @Nullable String body) {
        String code = null;
        if (body != null && !body.isEmpty()) {
            try {
                code = str(new JSONObject(body), "code");
            } catch (JSONException ignored) {
                // 본문이 JSON이 아니면 상태 코드로만 판단한다.
            }
        }
        if (code != null) {
            switch (code) {
                case "AUTH_REQUIRED":
                case "AUTH_PROVIDER_UNSUPPORTED":
                    return CollectionApi.Outcome.LOGIN_REQUIRED;
                case "AUTH_REGISTRATION_REQUIRED":
                    return CollectionApi.Outcome.REGISTRATION_REQUIRED;
                case "AUTH_EMAIL_NOT_VERIFIED":
                    return CollectionApi.Outcome.EMAIL_NOT_VERIFIED;
                case "AUTH_ACCOUNT_DELETING":
                    return CollectionApi.Outcome.ACCOUNT_DELETING;
                case "COLL_NOT_ELIGIBLE":
                    return CollectionApi.Outcome.NOT_ELIGIBLE;
                case "COLL_NOT_FOUND":
                case "COLL_STORY_NOT_FOUND":
                    return CollectionApi.Outcome.NOT_FOUND;
                case "COLL_REPLACE_CONFIRM_REQUIRED":
                    return CollectionApi.Outcome.REPLACE_CONFIRM_REQUIRED;
                case "COLL_PREVIEW_INVALID":
                    return CollectionApi.Outcome.PREVIEW_INVALID;
                case "COLL_REQUEST_ID_REUSED":
                    return CollectionApi.Outcome.REQUEST_ID_REUSED;
                case "AUTH_VERIFICATION_UNAVAILABLE":
                    return CollectionApi.Outcome.NETWORK;
                default:
                    break;
            }
        }
        if (httpStatus == 401) return CollectionApi.Outcome.LOGIN_REQUIRED;
        if (httpStatus == 404) return CollectionApi.Outcome.NOT_FOUND;
        if (httpStatus == 410) return CollectionApi.Outcome.PREVIEW_INVALID;
        if (httpStatus == 503) return CollectionApi.Outcome.NETWORK;
        return CollectionApi.Outcome.SERVER_ERROR;
    }

    // --- 대화 요약 미리보기 (POST /api/v1/ai/summary-previews) ---

    static String previewBody(String clientRequestId, SummaryContext context) throws JSONException {
        JSONObject body = new JSONObject()
                .put("clientRequestId", clientRequestId)
                .put("contextId", context.contextId)
                .put("chatSessionId", context.chatSessionId)
                .put("siteId", context.siteId)
                .put("storyId", context.storyId);
        // 한국어는 칸을 보내지 않는다. 서버는 없는 값을 ko로 본다(질문 요청과 같은 규칙).
        if (context.language != null) {
            body.put("language", context.language);
        }
        return body.toString();
    }

    static SummaryPreview preview(String body) throws JSONException {
        JSONObject p = new JSONObject(body);
        List<PreviewSource> sources = new ArrayList<>();
        JSONArray array = p.optJSONArray("sources");
        if (array != null) {
            for (int i = 0; i < array.length(); i++) {
                JSONObject s = array.getJSONObject(i);
                sources.add(new PreviewSource(s.getString("sourceId"), str(s, "title"), str(s, "publisher"), str(s, "url")));
            }
        }
        return new SummaryPreview(p.getString("previewId"), p.getString("storyId"), p.getString("text"), sources,
                p.getString("expiresAt"));
    }

    /** AI 오류 {requestId, error:{code, retryAt}} → 요약 선택 화면의 안내. */
    static SummaryApi.Failure previewFailure(int httpStatus, @Nullable String body) {
        String code = null;
        String retryAt = null;
        if (body != null && !body.isEmpty()) {
            try {
                JSONObject root = new JSONObject(body);
                JSONObject error = root.optJSONObject("error");
                JSONObject source = error != null ? error : root;
                code = str(source, "code");
                retryAt = source.has("retryAt") ? str(source, "retryAt") : null;
            } catch (JSONException ignored) {
                // 상태 코드로만 판단한다.
            }
        }
        SummaryApi.Kind kind;
        if ("AI_SUMMARY_NO_VALID_ANSWERS".equals(code) || "AI_CONTEXT_UNAVAILABLE".equals(code)) {
            kind = SummaryApi.Kind.NO_ANSWERS;
        } else if ("AI_REQUEST_IN_PROGRESS".equals(code)) {
            kind = SummaryApi.Kind.BUSY;
        } else if ("AI_SUMMARY_PREVIEW_INVALID".equals(code) || httpStatus == 410) {
            kind = SummaryApi.Kind.INVALID;
        } else if (httpStatus == 429) {
            kind = SummaryApi.Kind.LIMITED;
        } else if (httpStatus == 401 || httpStatus == 403) {
            kind = SummaryApi.Kind.LOGIN_REQUIRED;
        } else if ("AI_CONTENT_NOT_READY".equals(code) || "AI_NOT_CONFIGURED".equals(code)) {
            kind = SummaryApi.Kind.NOT_READY;
        } else if (httpStatus == 503 || httpStatus == 504) {
            kind = SummaryApi.Kind.NETWORK;
        } else {
            kind = SummaryApi.Kind.SERVER_ERROR;
        }
        return new SummaryApi.Failure(kind, retryAt);
    }

    @Nullable
    private static String str(JSONObject o, String key) throws JSONException {
        return o.isNull(key) ? null : o.getString(key);
    }
}

package kr.doggabi.masil.collection;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import kr.doggabi.masil.collection.CollectionModels.Detail;
import kr.doggabi.masil.collection.CollectionModels.Listing;
import kr.doggabi.masil.collection.CollectionModels.Saved;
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
            JSONArray array = summary.optJSONArray("sources");
            if (array != null) {
                for (int i = 0; i < array.length(); i++) {
                    JSONObject s = array.getJSONObject(i);
                    sources.add(new Source(s.getString("sourceId"), str(s, "title"), str(s, "url")));
                }
            }
        }
        return new Detail(d.getString("siteId"), d.getString("siteName"), d.getString("persona"),
                d.getString("storyId"), d.getString("storyTitle"), d.getString("acquiredAt"), summaryText, sources);
    }

    static Saved saved(String body) throws JSONException {
        JSONObject s = new JSONObject(body);
        return new Saved(s.getString("result"), s.getString("storyId"), s.getString("siteId"), s.getString("acquiredAt"));
    }

    /**
     * 첫 출시는 이야기만 저장한다. 처음 모을 때 서버가 청취 구간으로 고유 청취율 80%를 다시 확인한다.
     *
     * @param segments 실제로 재생된 [시작ms, 끝ms] 목록 (ListeningTracker.segments)
     */
    static String saveBody(String saveRequestId, String storyId, long durationMs, List<long[]> segments)
            throws JSONException {
        JSONArray list = new JSONArray();
        for (long[] s : segments) {
            list.put(new JSONArray().put(s[0]).put(s[1]));
        }
        return new JSONObject()
                .put("saveRequestId", saveRequestId)
                .put("storyId", storyId)
                .put("mode", "STORY_ONLY")
                .put("listening", new JSONObject().put("durationMs", durationMs).put("segments", list))
                .toString();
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
                case "AUTH_VERIFICATION_UNAVAILABLE":
                    return CollectionApi.Outcome.NETWORK;
                default:
                    break;
            }
        }
        if (httpStatus == 401) return CollectionApi.Outcome.LOGIN_REQUIRED;
        if (httpStatus == 404) return CollectionApi.Outcome.NOT_FOUND;
        if (httpStatus == 503) return CollectionApi.Outcome.NETWORK;
        return CollectionApi.Outcome.SERVER_ERROR;
    }

    @Nullable
    private static String str(JSONObject o, String key) throws JSONException {
        return o.isNull(key) ? null : o.getString(key);
    }
}

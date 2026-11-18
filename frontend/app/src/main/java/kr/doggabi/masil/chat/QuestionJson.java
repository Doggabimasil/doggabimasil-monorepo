package kr.doggabi.masil.chat;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

import kr.doggabi.masil.site.Presence;

/** 질문 API v0.1.0의 요청 본문을 만들고 View·Failure 응답을 화면용 결과로 바꾼다. */
public final class QuestionJson {

    /** 서버 작업 상태 중 아직 결과가 없는 상태. */
    public static final String STATE_PROCESSING = "PROCESSING";

    private QuestionJson() {
    }

    /** 새 작업에만 현재 위치를 붙인다. recentTurns는 RAG가 문맥을 지원할 때까지 비워 둔다. */
    public static String questionBody(QuestionRequest request, Presence presence) throws JSONException {
        return questionBody(request, presence, false);
    }

    /**
     * @param locationConsent 이용자가 위치기반서비스 이용약관 동의 화면을 거쳤을 때만 true.
     *                        서버는 동의 없는 위치 질문을 받지 않는다(AI_LOCATION_CONSENT_REQUIRED).
     */
    public static String questionBody(QuestionRequest request, Presence presence, boolean locationConsent)
            throws JSONException {
        JSONObject body = new JSONObject()
                .put("clientRequestId", request.clientRequestId)
                .put("contextId", request.contextId)
                .put("chatSessionId", request.sessionId)
                .put("siteId", request.siteId)
                .put("storyId", request.storyId)
                .put("question", request.question)
                .put("recentTurns", new JSONArray());
        if (presence != null) {
            body.put("presence", new JSONObject()
                    .put("latitude", presence.latitude)
                    .put("longitude", presence.longitude)
                    .put("accuracyMeters", presence.accuracyMeters)
                    .put("measuredAt", presence.measuredAt));
        }
        if (request.retryOfRequestId != null) {
            body.put("retryOfRequestId", request.retryOfRequestId);
        }
        if (locationConsent) {
            body.put("locationConsent", true);
        }
        return body.toString();
    }

    public static String receiptBody(String deliveryId) throws JSONException {
        return new JSONObject().put("deliveryId", deliveryId).toString();
    }

    public static String state(JSONObject view) {
        return view.optString("state", "");
    }

    /** 처리 중이 끝난 View를 결과로 바꾼다. */
    public static QuestionResult fromView(QuestionRequest request, JSONObject view) {
        String requestId = nullableString(view, "requestId");
        String state = state(view);
        JSONObject error = view.optJSONObject("error");
        String errorCode = error == null ? null : nullableString(error, "code");
        boolean retryable = error != null && error.optBoolean("retryable", false);
        JSONObject result = view.optJSONObject("result");

        // 다른 문맥·세션의 결과는 현재 화면에 표시하지 않는다.
        if (!request.contextId.equals(view.optString("contextId"))
                || !request.sessionId.equals(view.optString("chatSessionId"))) {
            return new QuestionResult(request.clientRequestId, requestId, AnswerStatus.FAILED,
                    null, null, null, false, "AI_CONTEXT_MISMATCH", false);
        }
        if (result != null && ("DELIVERY_PENDING".equals(state) || "COMPLETED".equals(state))) {
            AnswerStatus status = AnswerStatus.fromResult(nullableString(result, "status"));
            String deliveryId = "DELIVERY_PENDING".equals(state) ? nullableString(view, "deliveryId") : null;
            return new QuestionResult(request.clientRequestId, requestId, nullableString(result, "answerId"), status,
                    nullableString(result, "text"), sources(result.optJSONArray("sources")),
                    deliveryId, status.hasAnswer() && result.optBoolean("voiceEligible", false),
                    errorCode, false);
        }
        AnswerStatus status;
        switch (state) {
            case "CANCELLED":
                status = AnswerStatus.CANCELLED;
                break;
            case "TIMED_OUT":
                status = AnswerStatus.TIMED_OUT;
                break;
            case "RESULT_UNAVAILABLE":
                status = AnswerStatus.RESULT_UNAVAILABLE;
                break;
            default:
                // FAILED, 결과가 만료된 COMPLETED(AI_COMPLETED_RESULT_EXPIRED) 등
                status = AnswerStatus.FAILED;
                break;
        }
        return new QuestionResult(request.clientRequestId, requestId, status, null, null, null,
                false, errorCode, retryable);
    }

    /** 작업 생성 전 거절 등 HTTP 오류 응답을 결과로 바꾼다. 본문이 없거나 깨져도 처리한다. */
    public static QuestionResult fromFailure(QuestionRequest request, int httpStatus, String body) {
        String code = null;
        String requestId = null;
        boolean retryable = false;
        try {
            JSONObject failure = new JSONObject(body);
            requestId = nullableString(failure, "requestId");
            JSONObject error = failure.optJSONObject("error");
            if (error != null) {
                code = nullableString(error, "code");
                retryable = error.optBoolean("retryable", false);
            }
        } catch (JSONException | NullPointerException ignored) {
            // 본문 없는 오류도 HTTP 상태로 분기한다.
        }
        AnswerStatus status;
        if (httpStatus == 401 || "AUTH_EMAIL_NOT_VERIFIED".equals(code)) {
            status = AnswerStatus.AUTH_REQUIRED;
        } else if ("AI_NOT_ON_SITE".equals(code)) {
            status = AnswerStatus.NOT_ON_SITE;
        } else if ("AI_PRESENCE_UNVERIFIED".equals(code)) {
            status = AnswerStatus.LOCATION_UNVERIFIED;
        } else if ("AI_LOCATION_CONSENT_REQUIRED".equals(code)) {
            status = AnswerStatus.LOCATION_CONSENT_REQUIRED;
        } else if ("AI_PRESENCE_NOT_CONFIGURED".equals(code)) {
            status = AnswerStatus.LOCATION_NOT_CONFIGURED;
        } else if (httpStatus == 429) {
            status = AnswerStatus.RATE_LIMITED;
        } else {
            status = AnswerStatus.FAILED;
        }
        return new QuestionResult(request.clientRequestId, requestId, status, null, null, null,
                false, code, retryable);
    }

    /** 409 중 실제 중복 접수만 성공으로 취급한다. 요청 ID 충돌은 접수 성공이 아니다. */
    public static boolean reportAccepted(int httpStatus, String body) {
        if (httpStatus >= 200 && httpStatus < 300) return true;
        if (httpStatus != 409) return false;
        try {
            JSONObject error = new JSONObject(body).optJSONObject("error");
            return error != null && "AI_ANSWER_ALREADY_REPORTED".equals(error.optString("code"));
        } catch (JSONException | NullPointerException invalid) {
            return false;
        }
    }

    private static List<AnswerSource> sources(JSONArray array) {
        List<AnswerSource> list = new ArrayList<>();
        if (array == null) return list;
        for (int i = 0; i < array.length(); i++) {
            JSONObject s = array.optJSONObject(i);
            if (s == null) continue;
            list.add(new AnswerSource(s.optString("title"), s.optString("publisher"),
                    s.optString("url"), s.optString("evidence")));
        }
        return list;
    }

    private static String nullableString(JSONObject object, String key) {
        return object.isNull(key) ? null : object.optString(key, null);
    }
}

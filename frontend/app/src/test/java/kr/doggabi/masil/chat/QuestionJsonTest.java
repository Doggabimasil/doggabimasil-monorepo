package kr.doggabi.masil.chat;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;


public class QuestionJsonTest {
    @Test public void separatesOutsideMissingAndUnconfiguredLocation() {
        assertEquals(AnswerStatus.NOT_ON_SITE, QuestionJson.fromFailure(REQUEST,403,
                "{\"error\":{\"code\":\"AI_NOT_ON_SITE\"}}").status);
        assertEquals(AnswerStatus.LOCATION_UNVERIFIED, QuestionJson.fromFailure(REQUEST,403,
                "{\"error\":{\"code\":\"AI_PRESENCE_UNVERIFIED\"}}").status);
        assertEquals(AnswerStatus.LOCATION_NOT_CONFIGURED, QuestionJson.fromFailure(REQUEST,503,
                "{\"error\":{\"code\":\"AI_PRESENCE_NOT_CONFIGURED\"}}").status);
    }


    private static final QuestionRequest REQUEST = new QuestionRequest("JEONGNEUNG",
            "integration-jeongneung-01", "33333333-3333-4333-8333-333333333333",
            "22222222-2222-4222-8222-222222222222", "11111111-1111-4111-8111-111111111111",
            "정릉은 왜 옮겨졌어?", null);

    private static JSONObject view(String state, String result) throws Exception {
        return new JSONObject("{\"requestId\":\"44444444-4444-4444-8444-444444444444\","
                + "\"contextId\":\"" + REQUEST.contextId + "\",\"chatSessionId\":\"" + REQUEST.sessionId + "\","
                + "\"siteId\":\"JEONGNEUNG\",\"storyId\":\"integration-jeongneung-01\",\"state\":\"" + state + "\","
                + "\"result\":" + result + ",\"deliveryId\":\"55555555-5555-4555-8555-555555555555\","
                + "\"questionCharge\":\"PENDING\",\"deadlineAt\":\"2026-11-03T00:00:15Z\",\"error\":null}");
    }

    private static String result(String status, boolean voice) {
        return "{\"answerId\":\"66666666-6666-4666-8666-666666666666\",\"status\":\"" + status + "\","
                + "\"text\":\"답변\",\"sources\":[{\"sourceId\":\"H-J3\",\"chunkIds\":[\"H-J3\"],"
                + "\"title\":\"태종실록\",\"publisher\":\"국사편찬위원회\",\"url\":\"https://sillok.history.go.kr\","
                + "\"evidence\":\"근거\"}],\"voiceEligible\":" + voice + ",\"summaryEligible\":true,"
                + "\"contentVersion\":\"v\"}";
    }

    @Test
    public void questionBodyFollowsContract() throws Exception {
        JSONObject body = new JSONObject(QuestionJson.questionBody(REQUEST));
        assertEquals(REQUEST.clientRequestId, body.getString("clientRequestId"));
        assertEquals(REQUEST.sessionId, body.getString("chatSessionId"));
        assertEquals(0, body.getJSONArray("recentTurns").length());
        assertFalse(body.has("retryOfRequestId"));
    }

    /** 한국어는 language 칸을 보내지 않아 언어 칸을 모르는 서버에서도 그대로 동작하고, 다른 언어만 값을 보낸다. */
    @Test
    public void questionBodyCarriesLanguageOnlyWhenNotKorean() throws Exception {
        assertFalse(new JSONObject(QuestionJson.questionBody(REQUEST)).has("language"));
        QuestionRequest english = new QuestionRequest(REQUEST.siteId, REQUEST.storyId, REQUEST.sessionId, REQUEST.contextId,
                REQUEST.clientRequestId, "Why was the tomb moved?", null, "en");
        assertEquals("en", new JSONObject(QuestionJson.questionBody(english)).getString("language"));
    }

    /** 서버가 실제로 답한 언어를 결과에 담는다. 값이 없는 이전 서버 응답은 null(한국어)이다. */
    @Test
    public void resultCarriesTheAnswerLanguage() throws Exception {
        String localized = result("ANSWERED", true).replace("\"contentVersion\":\"v\"", "\"contentVersion\":\"v\",\"language\":\"zh-CN\"");
        assertEquals("zh-CN", QuestionJson.fromView(REQUEST, view("DELIVERY_PENDING", localized)).language);
        assertEquals(null, QuestionJson.fromView(REQUEST, view("DELIVERY_PENDING", result("ANSWERED", true))).language);
    }

    /** 위치정보는 기기 안에서만 판정한다. 질문 본문에 좌표·위치 관련 값이 실리면 안 된다. */
    @Test
    public void questionBodyNeverCarriesLocation() throws Exception {
        String raw = QuestionJson.questionBody(REQUEST);
        JSONObject body = new JSONObject(raw);
        assertFalse(body.has("presence"));
        assertFalse(body.has("locationConsent"));
        assertFalse(raw.contains("latitude"));
        assertFalse(raw.contains("longitude"));
        assertFalse(raw.contains("accuracyMeters"));
    }

    @Test
    public void answeredViewNeedsReceiptAndIsVoiceCandidate() throws Exception {
        QuestionResult r = QuestionJson.fromView(REQUEST, view("DELIVERY_PENDING", result("ANSWERED", true)));
        assertEquals(AnswerStatus.ANSWERED, r.status);
        assertEquals("66666666-6666-4666-8666-666666666666", r.answerId);
        assertFalse(r.answerId.equals(r.requestId));
        assertTrue(r.needsReceipt());
        assertTrue(r.voiceEligible);
        assertEquals("국사편찬위원회", r.sources.get(0).publisher);
    }

    @Test
    public void insufficientEvidenceIsNeverVoiced() throws Exception {
        QuestionResult r = QuestionJson.fromView(REQUEST,
                view("DELIVERY_PENDING", result("INSUFFICIENT_EVIDENCE", true)));
        assertEquals(AnswerStatus.INSUFFICIENT_EVIDENCE, r.status);
        assertFalse(r.voiceEligible);
        assertTrue(r.needsReceipt());
    }

    @Test
    public void completedViewDoesNotSendAnotherReceipt() throws Exception {
        QuestionResult r = QuestionJson.fromView(REQUEST, view("COMPLETED", result("PARTIAL", true)));
        assertEquals(AnswerStatus.PARTIAL, r.status);
        assertEquals("66666666-6666-4666-8666-666666666666", r.answerId);
        assertFalse(r.needsReceipt());
    }

    @Test
    public void otherContextIsRejected() throws Exception {
        JSONObject v = view("DELIVERY_PENDING", result("ANSWERED", true));
        v.put("contextId", "77777777-7777-4777-8777-777777777777");
        QuestionResult r = QuestionJson.fromView(REQUEST, v);
        assertEquals(AnswerStatus.FAILED, r.status);
        assertNull(r.text);
        assertFalse(r.needsReceipt());
    }

    @Test
    public void failureMapsNotOnSiteAndRateLimit() {
        String body = "{\"requestId\":null,\"error\":{\"code\":\"AI_NOT_ON_SITE\",\"message\":\"m\","
                + "\"retryable\":false,\"retryAt\":null}}";
        assertEquals(AnswerStatus.NOT_ON_SITE, QuestionJson.fromFailure(REQUEST, 403, body).status);
        assertEquals(AnswerStatus.RATE_LIMITED, QuestionJson.fromFailure(REQUEST, 429, "").status);
        assertEquals(AnswerStatus.AUTH_REQUIRED, QuestionJson.fromFailure(REQUEST, 401, null).status);
    }
    @Test
    public void serverWideProviderLimitKeepsItsCodeForTheBusyMessage() {
        String body = "{\"requestId\":null,\"error\":{\"code\":\"AI_PROVIDER_BUSY\",\"message\":\"m\","
                + "\"retryable\":true,\"retryAt\":\"2026-11-11T03:01:00.000Z\"}}";
        QuestionResult result = QuestionJson.fromFailure(REQUEST, 429, body);
        assertEquals(AnswerStatus.RATE_LIMITED, result.status);
        assertEquals("AI_PROVIDER_BUSY", result.errorCode);
        assertEquals(null, result.requestId);
    }
    @Test
    public void absentAnswerIdNeverFallsBackToQuestionId() throws Exception {
        JSONObject v = view("COMPLETED", result("ANSWERED", true));
        v.getJSONObject("result").remove("answerId");
        QuestionResult r = QuestionJson.fromView(REQUEST, v);
        assertNull(r.answerId);
        assertEquals("44444444-4444-4444-8444-444444444444", r.requestId);
    }

    @Test
    public void reportConflictRequiresConfirmedDuplicate() {
        assertTrue(QuestionJson.reportAccepted(200, "{\"state\":\"RECEIVED\"}"));
        String duplicate = "{\"error\":{\"code\":\"AI_ANSWER_ALREADY_REPORTED\"}}";
        assertTrue(QuestionJson.reportAccepted(409, duplicate));
        assertFalse(QuestionJson.reportAccepted(500, duplicate));
        assertFalse(QuestionJson.reportAccepted(409,
                "{\"error\":{\"code\":\"AI_REQUEST_ID_REUSED\"}}"));
        for (String invalid : new String[]{null, "", "not json", "{}", "{\"error\":null}"}) {
            assertFalse(QuestionJson.reportAccepted(409, invalid));
        }
    }

}

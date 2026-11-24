package kr.doggabi.masil.collection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import kr.doggabi.masil.collection.CollectionModels.Detail;
import kr.doggabi.masil.collection.CollectionModels.Listing;
import kr.doggabi.masil.collection.CollectionModels.Saved;

/** 서버 COLLECTION_API.md 예시 응답을 그대로 읽는지 확인한다. */
public class CollectionJsonTest {

    @Test
    public void listingReadsCollectedAndEmptySlots() throws Exception {
        Listing listing = CollectionJson.listing("{\"collectedCount\":1,\"totalCount\":3,\"slots\":["
                + "{\"siteId\":\"JEONGNEUNG\",\"siteName\":\"정릉\",\"persona\":\"신덕왕후\",\"storyId\":\"JEONGNEUNG-01\","
                + "\"storyTitle\":\"도성 밖으로 옮겨진 능\",\"collected\":true,\"acquiredAt\":\"2026-11-04T05:12:00Z\","
                + "\"summary\":{\"updatedAt\":\"2026-11-04T05:12:00Z\"}},"
                + "{\"siteId\":\"UIREUNG\",\"siteName\":\"의릉\",\"persona\":\"경종\",\"storyId\":\"UIREUNG-01\","
                + "\"storyTitle\":\"위아래로 놓인 두 봉분\",\"collected\":false,\"acquiredAt\":null,\"summary\":null}]}");

        assertEquals(1, listing.collectedCount);
        assertEquals(3, listing.totalCount);
        assertEquals(2, listing.slots.size());
        assertTrue(listing.slots.get(0).collected);
        assertTrue(listing.slots.get(0).hasSummary);
        assertEquals("2026-11-04T05:12:00Z", listing.slots.get(0).acquiredAt);
        assertFalse(listing.slots.get(1).collected);
        assertFalse(listing.slots.get(1).hasSummary);
        assertNull(listing.slots.get(1).acquiredAt);
    }

    @Test
    public void detailWithoutSummaryHasNoTextAndNoSources() throws Exception {
        Detail detail = CollectionJson.detail("{\"siteId\":\"JEONGNEUNG\",\"siteName\":\"정릉\",\"persona\":\"신덕왕후\","
                + "\"storyId\":\"JEONGNEUNG-01\",\"storyTitle\":\"도성 밖으로 옮겨진 능\","
                + "\"acquiredAt\":\"2026-11-04T05:12:00Z\",\"summary\":null}");

        assertNull(detail.summaryText);
        assertTrue(detail.sources.isEmpty());
        assertTrue(detail.storySources.isEmpty()); // 이전 서버 응답도 읽는다
    }

    @Test
    public void storySourcesDoNotCreateOrReplaceASavedSummary() throws Exception {
        JSONObject body = new JSONObject("{\"siteId\":\"JEONGNEUNG\",\"siteName\":\"정릉\",\"persona\":\"신덕왕후\","
                + "\"storyId\":\"JEONGNEUNG-01\",\"storyTitle\":\"도성 밖으로 옮겨진 능\","
                + "\"acquiredAt\":\"2026-11-04T05:12:00Z\",\"summary\":null,"
                + "\"storySources\":[{\"sourceId\":\"story-1\",\"title\":\"해설 원문\",\"url\":\"https://example.com/story\"}]}");
        Detail storyOnly = CollectionJson.detail(body.toString());
        assertNull(storyOnly.summaryText);
        assertTrue(storyOnly.sources.isEmpty());
        assertEquals("story-1", storyOnly.storySources.get(0).sourceId);

        body.put("summary", new JSONObject("{\"text\":\"저장한 요약\",\"sources\":["
                + "{\"sourceId\":\"summary-1\",\"title\":\"요약 원문\",\"url\":\"https://example.com/summary\"}]}"));
        Detail withSummary = CollectionJson.detail(body.toString());
        assertEquals("저장한 요약", withSummary.summaryText);
        assertEquals("summary-1", withSummary.sources.get(0).sourceId);
        assertEquals("story-1", withSummary.storySources.get(0).sourceId);
    }

    @Test
    public void detailKeepsSourceOrderAndMissingTitles() throws Exception {
        Detail detail = CollectionJson.detail("{\"siteId\":\"JEONGNEUNG\",\"siteName\":\"정릉\",\"persona\":\"신덕왕후\","
                + "\"storyId\":\"JEONGNEUNG-01\",\"storyTitle\":\"t\",\"acquiredAt\":\"2026-11-04T05:12:00Z\","
                + "\"summary\":{\"text\":\"요약\",\"updatedAt\":\"2026-11-04T05:12:00Z\",\"sources\":["
                + "{\"sourceId\":\"jn-001\",\"title\":\"서울 정릉\",\"url\":\"https://example.com\"},"
                + "{\"sourceId\":\"gone\",\"title\":null,\"url\":null}]}}");

        assertEquals("요약", detail.summaryText);
        assertEquals(2, detail.sources.size());
        assertEquals("서울 정릉", detail.sources.get(0).title);
        assertNull(detail.sources.get(1).title);
    }

    @Test
    public void saveBodyIsStoryOnlyWithListenedSegments() throws Exception {
        SaveAttempt attempt = SaveAttempt.storyOnly("u1", "JEONGNEUNG-01", 201_000L,
                java.util.Arrays.asList(new long[] {0, 60_000}, new long[] {75_000, 201_000}), 7);
        JSONObject body = new JSONObject(CollectionJson.saveBody(attempt));

        assertEquals(attempt.saveRequestId, body.getString("saveRequestId"));
        assertEquals("JEONGNEUNG-01", body.getString("storyId"));
        assertEquals("STORY_ONLY", body.getString("mode"));
        assertFalse(body.has("summaryPreviewId"));
        JSONObject listening = body.getJSONObject("listening");
        assertEquals(201_000L, listening.getLong("durationMs"));
        assertEquals(2, listening.getJSONArray("segments").length());
        assertEquals(75_000L, listening.getJSONArray("segments").getJSONArray(1).getLong(0));
    }

    @Test
    public void summarySaveSendsOnlyPreviewIdAndReplaceKeepsTheSameRequestId() throws Exception {
        SaveAttempt attempt = SaveAttempt.withSummary("u1", "JEONGNEUNG-01", 10_000L,
                java.util.Collections.singletonList(new long[] {0, 10_000}), 7, "preview-1");
        JSONObject body = new JSONObject(CollectionJson.saveBody(attempt));
        assertEquals("WITH_SUMMARY", body.getString("mode"));
        assertEquals("preview-1", body.getString("summaryPreviewId"));
        assertFalse(body.getBoolean("replaceConfirmed"));
        assertFalse(body.has("text"));      // 요약 본문 · 출처는 앱이 보내지 않는다
        assertFalse(body.has("sources"));

        JSONObject replace = new JSONObject(CollectionJson.saveBody(attempt.confirmReplace()));
        assertEquals(attempt.saveRequestId, replace.getString("saveRequestId"));
        assertTrue(replace.getBoolean("replaceConfirmed"));
    }

    @Test
    public void savedResultDecidesPopup() throws Exception {
        Saved created = CollectionJson.saved("{\"result\":\"CREATED\",\"storyId\":\"JEONGNEUNG-01\","
                + "\"siteId\":\"JEONGNEUNG\",\"acquiredAt\":\"2026-11-04T05:12:00Z\",\"summary\":\"SAVED\",\"replayed\":false}");
        Saved again = CollectionJson.saved("{\"result\":\"ALREADY_COLLECTED\",\"storyId\":\"JEONGNEUNG-01\","
                + "\"siteId\":\"JEONGNEUNG\",\"acquiredAt\":\"2026-11-04T05:12:00Z\",\"summary\":\"REPLACED\",\"replayed\":true}");
        Saved old = CollectionJson.saved("{\"result\":\"ALREADY_COLLECTED\",\"storyId\":\"JEONGNEUNG-01\","
                + "\"siteId\":\"JEONGNEUNG\",\"acquiredAt\":\"2026-11-04T05:12:00Z\",\"replayed\":false}");

        assertTrue(created.created());
        assertTrue(created.summaryChanged());
        assertFalse(again.created());
        assertTrue(again.replayed);
        assertEquals(Saved.SUMMARY_REPLACED, again.summary);
        assertEquals(Saved.SUMMARY_NONE, old.summary);   // summary가 없는 응답은 NONE
    }

    @Test
    public void previewReadsExcerptAndSources() throws Exception {
        CollectionModels.SummaryPreview preview = CollectionJson.preview("{\"previewId\":\"p1\",\"contextId\":\"c\","
                + "\"chatSessionId\":\"s\",\"siteId\":\"JEONGNEUNG\",\"storyId\":\"JEONGNEUNG-01\","
                + "\"text\":\"근거 문장\",\"sources\":[{\"sourceId\":\"src-1\",\"chunkIds\":[\"c1\"],"
                + "\"title\":\"서울 정릉\",\"publisher\":\"국가유산청\",\"url\":\"https://example.org\",\"evidence\":\"e\"}],"
                + "\"answerIds\":[\"a1\"],\"contentVersion\":\"v1\",\"expiresAt\":\"2026-11-06T09:30:00.000Z\","
                + "\"strategy\":\"VERIFIED_FACT_EXTRACT_V1\"}");
        assertEquals("p1", preview.previewId);
        assertEquals("근거 문장", preview.text);
        assertEquals(1, preview.sources.size());
        assertEquals("국가유산청", preview.sources.get(0).publisher);
    }

    @Test
    public void previewBodyUsesTheQuestionContextAsIs() throws Exception {
        SummaryContext context = new SummaryContext("u1", "ctx", "session", "JEONGNEUNG", "JEONGNEUNG-01");
        JSONObject body = new JSONObject(CollectionJson.previewBody("req-1", context));
        assertEquals("req-1", body.getString("clientRequestId"));
        assertEquals("ctx", body.getString("contextId"));
        assertEquals("session", body.getString("chatSessionId"));
        assertEquals("JEONGNEUNG-01", body.getString("storyId"));
        assertFalse(body.has("answerIds"));
        // 한국어는 language 칸을 보내지 않고, 영어·중국어는 그 언어를 보낸다
        assertFalse(body.has("language"));
        SummaryContext english = new SummaryContext("u1", "ctx", "session", "JEONGNEUNG", "JEONGNEUNG-01", "en");
        assertEquals("en", new JSONObject(CollectionJson.previewBody("req-1", english)).getString("language"));
        // 앱 언어가 바뀌면 다른 요약으로 본다: 이전 언어의 미리보기를 다시 쓰지 않는다
        assertFalse(context.sameConversation(english));
        // 이야기 ID를 바꾸지 않는다: 내부 실험용 이야기는 도감 이야기와 맞지 않는다
        assertFalse(new SummaryContext("u1", "c", "s", "JEONGNEUNG", "integration-jeongneung-01")
                .matches("JEONGNEUNG", "JEONGNEUNG-01"));
    }

    @Test
    public void previewErrorsMapToChoices() {
        assertEquals(SummaryApi.Kind.NO_ANSWERS, CollectionJson.previewFailure(409,
                "{\"requestId\":null,\"error\":{\"code\":\"AI_SUMMARY_NO_VALID_ANSWERS\"}}").kind);
        assertEquals(SummaryApi.Kind.NO_ANSWERS, CollectionJson.previewFailure(409,
                "{\"error\":{\"code\":\"AI_CONTEXT_UNAVAILABLE\"}}").kind);
        assertEquals(SummaryApi.Kind.BUSY, CollectionJson.previewFailure(409,
                "{\"error\":{\"code\":\"AI_REQUEST_IN_PROGRESS\"}}").kind);
        assertEquals(SummaryApi.Kind.INVALID, CollectionJson.previewFailure(410,
                "{\"error\":{\"code\":\"AI_SUMMARY_PREVIEW_INVALID\"}}").kind);
        SummaryApi.Failure limited = CollectionJson.previewFailure(429,
                "{\"error\":{\"code\":\"AI_SUMMARY_DAILY_LIMIT\",\"retryAt\":\"2026-11-06T15:00:00Z\"}}");
        assertEquals(SummaryApi.Kind.LIMITED, limited.kind);
        assertEquals("2026-11-06T15:00:00Z", limited.retryAt);
        assertEquals(SummaryApi.Kind.LOGIN_REQUIRED, CollectionJson.previewFailure(403,
                "{\"error\":{\"code\":\"AUTH_REGISTRATION_REQUIRED\"}}").kind);
        assertEquals(SummaryApi.Kind.NETWORK, CollectionJson.previewFailure(503, "").kind);
        assertEquals(SummaryApi.Kind.SERVER_ERROR, CollectionJson.previewFailure(500, "not json").kind);
    }

    @Test
    public void errorCodesMapToScreens() {
        assertEquals(CollectionApi.Outcome.EMAIL_NOT_VERIFIED,
                CollectionJson.outcomeForError(403, "{\"code\":\"AUTH_EMAIL_NOT_VERIFIED\"}"));
        assertEquals(CollectionApi.Outcome.NOT_FOUND,
                CollectionJson.outcomeForError(404, "{\"code\":\"COLL_NOT_FOUND\"}"));
        assertEquals(CollectionApi.Outcome.NOT_ELIGIBLE,
                CollectionJson.outcomeForError(403, "{\"code\":\"COLL_NOT_ELIGIBLE\"}"));
        assertEquals(CollectionApi.Outcome.REPLACE_CONFIRM_REQUIRED,
                CollectionJson.outcomeForError(409, "{\"code\":\"COLL_REPLACE_CONFIRM_REQUIRED\"}"));
        assertEquals(CollectionApi.Outcome.PREVIEW_INVALID,
                CollectionJson.outcomeForError(410, "{\"code\":\"COLL_PREVIEW_INVALID\"}"));
        assertEquals(CollectionApi.Outcome.REQUEST_ID_REUSED,
                CollectionJson.outcomeForError(409, "{\"code\":\"COLL_REQUEST_ID_REUSED\"}"));
        assertEquals(CollectionApi.Outcome.LOGIN_REQUIRED, CollectionJson.outcomeForError(401, ""));
        assertEquals(CollectionApi.Outcome.NETWORK,
                CollectionJson.outcomeForError(503, "{\"code\":\"AUTH_VERIFICATION_UNAVAILABLE\"}"));
        assertEquals(CollectionApi.Outcome.SERVER_ERROR, CollectionJson.outcomeForError(500, "not json"));
    }

    @Test
    public void datesShowInLocalZone() {
        java.util.TimeZone original = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Asia/Seoul"));
            // UTC 11/3 20:00 = 서울 11/4 05:00
            assertEquals("11.4", CollectionArt.shortDate("2026-11-03T20:00:00Z"));
            assertEquals("11월 4일", CollectionArt.monthDay("2026-11-03T20:00:00Z"));
            assertEquals("2026.11.04", CollectionArt.fullDate("2026-11-03T20:00:00Z"));
            assertEquals("", CollectionArt.shortDate(null));
        } finally {
            java.util.TimeZone.setDefault(original);
        }
    }
}

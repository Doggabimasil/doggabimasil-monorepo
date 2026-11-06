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
        JSONObject body = new JSONObject(CollectionJson.saveBody("req-1", "JEONGNEUNG-01", 201_000L,
                java.util.Arrays.asList(new long[] {0, 60_000}, new long[] {75_000, 201_000})));

        assertEquals("req-1", body.getString("saveRequestId"));
        assertEquals("JEONGNEUNG-01", body.getString("storyId"));
        assertEquals("STORY_ONLY", body.getString("mode"));
        JSONObject listening = body.getJSONObject("listening");
        assertEquals(201_000L, listening.getLong("durationMs"));
        assertEquals(2, listening.getJSONArray("segments").length());
        assertEquals(75_000L, listening.getJSONArray("segments").getJSONArray(1).getLong(0));
    }

    @Test
    public void savedResultDecidesPopup() throws Exception {
        Saved created = CollectionJson.saved("{\"result\":\"CREATED\",\"storyId\":\"JEONGNEUNG-01\","
                + "\"siteId\":\"JEONGNEUNG\",\"acquiredAt\":\"2026-11-04T05:12:00Z\",\"replayed\":false}");
        Saved again = CollectionJson.saved("{\"result\":\"ALREADY_COLLECTED\",\"storyId\":\"JEONGNEUNG-01\","
                + "\"siteId\":\"JEONGNEUNG\",\"acquiredAt\":\"2026-11-04T05:12:00Z\",\"replayed\":false}");

        assertTrue(created.created());
        assertFalse(again.created());
    }

    @Test
    public void errorCodesMapToScreens() {
        assertEquals(CollectionApi.Outcome.EMAIL_NOT_VERIFIED,
                CollectionJson.outcomeForError(403, "{\"code\":\"AUTH_EMAIL_NOT_VERIFIED\"}"));
        assertEquals(CollectionApi.Outcome.NOT_FOUND,
                CollectionJson.outcomeForError(404, "{\"code\":\"COLL_NOT_FOUND\"}"));
        assertEquals(CollectionApi.Outcome.NOT_ELIGIBLE,
                CollectionJson.outcomeForError(403, "{\"code\":\"COLL_NOT_ELIGIBLE\"}"));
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

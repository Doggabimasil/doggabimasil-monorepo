package kr.doggabi.masil.site;

import org.json.JSONObject;
import org.json.JSONException;
import org.junit.Test;
import static org.junit.Assert.*;

public class SiteStoryTest {
    @Test public void responseCarriesTheSelectedStoryIdentityAndTitle() throws Exception {
        Site site = SiteResponse.parse(SiteDataTest.fixture(), true).items.get(0);
        assertEquals("JEONGNEUNG-01", site.story.storyId);
        assertEquals("도성 밖으로 옮겨진 능", site.story.title);
        assertTrue(site.story.hasBundledAudio(site.siteId));
    }
    @Test public void markerOnlyResponseDoesNotInventNarration() throws Exception {
        JSONObject json = new JSONObject(SiteDataTest.fixture());
        json.getJSONArray("items").getJSONObject(0).remove("story");
        assertNull(SiteResponse.parse(json.toString(), true).items.get(0).story);
    }
    @Test public void unknownStoryOrWrongPlaceNeverUsesJeongneungAudio() throws Exception {
        SiteStory unknown = new SiteStory("JEONGNEUNG-02", "다른 이야기");
        assertFalse(unknown.hasBundledAudio("JEONGNEUNG"));
        SiteStory known = new SiteStory("JEONGNEUNG-01", "정릉 이야기");
        assertFalse(known.hasBundledAudio("SIMWOOJANG"));
        assertTrue(new SiteStory("SIMWOOJANG-01", "북쪽을 향한 집").hasBundledAudio("SIMWOOJANG"));
        assertFalse(new SiteStory("SIMWOOJANG-01", "북쪽을 향한 집").hasBundledAudio("UIREUNG"));
    }
    @Test public void malformedStoryIsRejectedBeforeReplacingCache() throws Exception {
        for (Object value : new Object[]{"wrong", new JSONObject().put("storyId", "").put("title", "title"),
                new JSONObject().put("storyId", "JEONGNEUNG-01")}) {
            JSONObject json = new JSONObject(SiteDataTest.fixture());
            json.getJSONArray("items").getJSONObject(0).put("story", value);
            assertThrows(JSONException.class, () -> SiteResponse.parse(json.toString(), true));
        }
    }
    @Test public void cachedResponsePreservesStoryMetadata() throws Exception {
        java.nio.file.Path directory = java.nio.file.Files.createTempDirectory("site-story-test");
        try {
            SiteCache cache = new SiteCache(directory.toFile(), "test", true);
            cache.write(SiteResponse.parse(SiteDataTest.fixture(), true), java.time.Instant.now());
            assertEquals("JEONGNEUNG-01", cache.read().response.items.get(0).story.storyId);
        } finally {
            try (java.util.stream.Stream<java.nio.file.Path> paths = java.nio.file.Files.walk(directory)) {
                paths.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }
}

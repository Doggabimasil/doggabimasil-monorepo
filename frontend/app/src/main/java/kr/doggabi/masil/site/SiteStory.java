package kr.doggabi.masil.site;

/** Public story metadata. Server IDs never become arbitrary asset paths or URLs. */
public final class SiteStory {
    public static final String JEONGNEUNG_STORY_ID = "JEONGNEUNG-01";
    public static final String SIMWOOJANG_STORY_ID = "SIMWOOJANG-01";
    public static final String UIREUNG_STORY_ID = "UIREUNG-01";
    public final String storyId, title;
    SiteStory(String storyId, String title) { this.storyId = storyId; this.title = title; }
    public boolean hasBundledAudio(String siteId) {
        return "JEONGNEUNG".equals(siteId) && JEONGNEUNG_STORY_ID.equals(storyId)
                || "SIMWOOJANG".equals(siteId) && SIMWOOJANG_STORY_ID.equals(storyId)
                || "UIREUNG".equals(siteId) && UIREUNG_STORY_ID.equals(storyId);
    }
}

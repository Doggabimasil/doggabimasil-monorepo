package kr.doggabi.masil.collection;

/** 도감에 담을 이야기 하나 (해설 화면 StoryContent · 도감 칸 Slot에서 만든다). ID는 변환하지 않는다. */
final class StoryRef {
    final String storyId;
    final String siteId;
    final String siteName;
    final String persona;
    final String title;

    StoryRef(String storyId, String siteId, String siteName, String persona, String title) {
        this.storyId = storyId;
        this.siteId = siteId;
        this.siteName = siteName;
        this.persona = persona;
        this.title = title;
    }
}

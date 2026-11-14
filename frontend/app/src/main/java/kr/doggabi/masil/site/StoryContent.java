package kr.doggabi.masil.site;

import androidx.annotation.DrawableRes;

import kr.doggabi.masil.R;

/**
 * 정릉 MVP 해설의 장소·이야기 정보. 재생 자격은 별도 현장 정책에서 확인한다.
 */
public final class StoryContent {
    public final String siteId;
    public final String storyId;
    public final String siteName;
    public final String persona;
    public final String title;
    /** assets 안의 해설 음성 경로. 서버 파일 제공이 정해지면 URL로 바꾼다. */
    public final String audioAsset;
    /** 연주 상세 화면과 같은 장소 실사진. SiteArtwork의 출처·이용 조건을 공유한다. */
    @DrawableRes
    public final int photoRes;
    @DrawableRes
    public final int personaAvatarRes;

    public StoryContent(String siteId, String storyId, String siteName, String persona,
                        String title, String audioAsset,
                        @DrawableRes int photoRes, @DrawableRes int personaAvatarRes) {
        this.siteId = siteId;
        this.storyId = storyId;
        this.siteName = siteName;
        this.persona = persona;
        this.title = title;
        this.audioAsset = audioAsset;
        this.photoRes = photoRes;
        this.personaAvatarRes = personaAvatarRes;
    }

    /** Only bundled stories (정릉·심우장) are playable; absent/unknown metadata has no fallback. */
    public static StoryContent fromSite(Site site) {
        if (site == null || site.story == null || !site.story.hasBundledAudio(site.siteId)) return null;
        StoryContent bundled = forSite(site.siteId);
        return new StoryContent(site.siteId, site.story.storyId, site.name, site.persona,
                site.story.title, bundled.audioAsset, bundled.photoRes, bundled.personaAvatarRes);
    }

    public String transcriptAsset() { return audioAsset.replaceFirst("\\.wav$", ".txt"); }

    /** 앱에 음원이 들어 있는 장소의 기본 이야기. 없으면 null. */
    public static StoryContent forSite(String siteId) {
        if ("JEONGNEUNG".equals(siteId)) return jeongneung();
        if ("SIMWOOJANG".equals(siteId)) return simwoojang();
        return null;
    }

    /**
     * 심우장 기본 해설. story_id·제목은 back-develop CollectionLocalSeed(SIMWOOJANG-01 「북쪽을 향한 집」) 기준.
     * 인물 초상 이미지는 실제 사진·복원 초상으로 오해되지 않도록 쓰지 않고 장소 사진을 아바타로 쓴다.
     */
    public static StoryContent simwoojang() {
        return new StoryContent("SIMWOOJANG", SiteStory.SIMWOOJANG_STORY_ID, "심우장", "한용운",
                "북쪽을 향한 집", "narration/simwoojang_01.wav",
                R.drawable.site_simwoojang, R.drawable.site_simwoojang);
    }

    /** site_id·인물은 back-develop V2__seed_sites.sql 기준. story_id는 JEONGNEUNG-01, 제목은 Figma 정릉 해설 기준. */
    public static StoryContent jeongneung() {
        return new StoryContent("JEONGNEUNG", SiteStory.JEONGNEUNG_STORY_ID, "정릉", "신덕왕후",
                "도성 밖으로 옮겨진 능", "narration/jeongneung_01.wav",
                R.drawable.site_jeongneung, R.drawable.yeon_avatar_sindeok);
    }
}

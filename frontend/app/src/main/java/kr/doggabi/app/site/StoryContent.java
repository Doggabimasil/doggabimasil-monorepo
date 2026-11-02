package kr.doggabi.app.site;

import androidx.annotation.DrawableRes;

import kr.doggabi.app.R;

/**
 * 해설 화면이 받는 장소·이야기 정보. 예림의 장소 선택 연결 전까지 임시 값을 쓴다.
 */
public final class StoryContent {
    public final String siteId;
    public final String storyId;
    public final String siteName;
    public final String persona;
    public final String title;
    /** assets 안의 해설 음성 경로. 서버 파일 제공이 정해지면 URL로 바꾼다. */
    public final String audioAsset;
    /** 장소 실사진. 출처는 Figma 원섭 구역의 장소 실사진·출처 섹션 참고. */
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

    /** site_id·인물은 back-develop V2__seed_sites.sql 기준. story_id는 임시, 제목은 Figma 정릉 해설 기준. */
    public static StoryContent jeongneung() {
        return new StoryContent("JEONGNEUNG", "JEONGNEUNG-01", "정릉", "신덕왕후",
                "도성 밖으로 옮겨진 능", "narration/jeongneung_01_sample.wav",
                R.drawable.photo_jeongneung, R.drawable.avatar_sindeok);
    }
}

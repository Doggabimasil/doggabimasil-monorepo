package kr.doggabi.masil.narration;

import java.util.Collections;
import java.util.List;

/**
 * 장소 상세의 "골라 듣기"에 나오는 주제별 도슨트 해설 한 편.
 * 음성 파일(audioAsset 또는 audioUrl)이 없으면 {@link #hasAudio()}가 false이고 화면은 "준비 중"으로 보여준다.
 */
public final class NarrationTopic {

    /** 해설 진행 위치(ms)에 맞춰 한 번 울리는 연출 효과음. */
    public static final class SfxCue {
        public final long atMs;
        public final String sfx;

        public SfxCue(long atMs, String sfx) {
            this.atMs = atMs;
            this.sfx = sfx;
        }
    }

    /** 대본의 근거 자료. */
    public static final class SourceReference {
        public final String publisher;
        public final String title;
        public final String url;

        public SourceReference(String publisher, String title, String url) {
            this.publisher = publisher;
            this.title = title;
            this.url = url;
        }
    }

    public final String narrationId;
    public final String siteId;
    public final int displayOrder;
    public final String category;
    public final String title;
    public final String description;
    /** assets 안의 대본(글자) 경로. */
    public final String scriptAsset;
    /** assets 안의 음성 경로. 없으면 null. */
    public final String audioAsset;
    /** 서버 제공 음성 URL. 아직 쓰지 않으며 null. */
    public final String audioUrl;
    /** 음성 길이. 음성이 없으면 대본 기준 예상 길이. */
    public final long durationMs;
    public final String bgmAsset;
    public final List<SfxCue> sfxCues;
    /** 말소리 구간 [시작ms, 끝ms]. 배경음 더킹에 쓴다. */
    public final long[][] speech;
    public final List<SourceReference> sourceReferences;

    public NarrationTopic(String narrationId, String siteId, int displayOrder, String category, String title,
                          String description, String scriptAsset, String audioAsset, String audioUrl,
                          long durationMs, String bgmAsset, List<SfxCue> sfxCues, long[][] speech,
                          List<SourceReference> sourceReferences) {
        this.narrationId = narrationId;
        this.siteId = siteId;
        this.displayOrder = displayOrder;
        this.category = category;
        this.title = title;
        this.description = description;
        this.scriptAsset = scriptAsset;
        this.audioAsset = audioAsset;
        this.audioUrl = audioUrl;
        this.durationMs = durationMs;
        this.bgmAsset = bgmAsset;
        this.sfxCues = Collections.unmodifiableList(sfxCues);
        this.speech = speech;
        this.sourceReferences = Collections.unmodifiableList(sourceReferences);
    }

    public boolean hasAudio() {
        return audioAsset != null;
    }

    /** 음성 파일이 실제로 없을 때 같은 내용으로 "준비 중" 상태를 만든다. */
    public NarrationTopic withoutAudio() {
        return new NarrationTopic(narrationId, siteId, displayOrder, category, title, description, scriptAsset,
                null, audioUrl, durationMs, bgmAsset, sfxCues, speech, sourceReferences);
    }
}

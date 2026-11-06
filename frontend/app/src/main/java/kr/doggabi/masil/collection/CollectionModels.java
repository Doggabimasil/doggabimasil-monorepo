package kr.doggabi.masil.collection;

import androidx.annotation.Nullable;

import java.util.Collections;
import java.util.List;

/** 도감 API 응답 (backend/COLLECTION_API.md). 시각은 서버가 주는 UTC ISO-8601 문자열 그대로 둔다. */
public final class CollectionModels {

    private CollectionModels() {
    }

    /** 도깨비불 한 칸 = 첫 출시 이야기 하나. */
    public static final class Slot {
        public final String siteId;
        public final String siteName;
        public final String persona;
        public final String storyId;
        public final String storyTitle;
        public final boolean collected;
        @Nullable public final String acquiredAt;
        public final boolean hasSummary;

        public Slot(String siteId, String siteName, String persona, String storyId, String storyTitle,
                    boolean collected, @Nullable String acquiredAt, boolean hasSummary) {
            this.siteId = siteId;
            this.siteName = siteName;
            this.persona = persona;
            this.storyId = storyId;
            this.storyTitle = storyTitle;
            this.collected = collected;
            this.acquiredAt = acquiredAt;
            this.hasSummary = hasSummary;
        }
    }

    public static final class Listing {
        public final int collectedCount;
        public final int totalCount;
        public final List<Slot> slots;

        public Listing(int collectedCount, int totalCount, List<Slot> slots) {
            this.collectedCount = collectedCount;
            this.totalCount = totalCount;
            this.slots = Collections.unmodifiableList(slots);
        }
    }

    public static final class Source {
        public final String sourceId;
        @Nullable public final String title;
        @Nullable public final String url;

        public Source(String sourceId, @Nullable String title, @Nullable String url) {
            this.sourceId = sourceId;
            this.title = title;
            this.url = url;
        }
    }

    /** 내가 모은 이야기 하나. 저장한 대화 요약이 없으면 summaryText는 null. */
    public static final class Detail {
        public final String siteId;
        public final String siteName;
        public final String persona;
        public final String storyId;
        public final String storyTitle;
        public final String acquiredAt;
        @Nullable public final String summaryText;
        public final List<Source> sources;

        public Detail(String siteId, String siteName, String persona, String storyId, String storyTitle,
                      String acquiredAt, @Nullable String summaryText, List<Source> sources) {
            this.siteId = siteId;
            this.siteName = siteName;
            this.persona = persona;
            this.storyId = storyId;
            this.storyTitle = storyTitle;
            this.acquiredAt = acquiredAt;
            this.summaryText = summaryText;
            this.sources = Collections.unmodifiableList(sources);
        }
    }

    /** 저장 결과. CREATED일 때만 획득 팝업을 띄운다. */
    public static final class Saved {
        public static final String CREATED = "CREATED";

        public final String result;
        public final String storyId;
        public final String siteId;
        public final String acquiredAt;

        public Saved(String result, String storyId, String siteId, String acquiredAt) {
            this.result = result;
            this.storyId = storyId;
            this.siteId = siteId;
            this.acquiredAt = acquiredAt;
        }

        public boolean created() {
            return CREATED.equals(result);
        }
    }
}

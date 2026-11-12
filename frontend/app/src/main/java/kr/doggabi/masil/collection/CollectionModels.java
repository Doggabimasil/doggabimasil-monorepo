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
        /** 해설의 공개 출처. 저장된 대화 요약의 출처와 구분한다. */
        public final List<Source> storySources;

        public Detail(String siteId, String siteName, String persona, String storyId, String storyTitle,
                      String acquiredAt, @Nullable String summaryText, List<Source> sources, List<Source> storySources) {
            this.siteId = siteId;
            this.siteName = siteName;
            this.persona = persona;
            this.storyId = storyId;
            this.storyTitle = storyTitle;
            this.acquiredAt = acquiredAt;
            this.summaryText = summaryText;
            this.sources = Collections.unmodifiableList(sources);
            this.storySources = Collections.unmodifiableList(storySources);
        }
    }

    /**
     * 저장 결과. 새로 모았을 때(CREATED)만 획득 팝업을 띄우고, 같은 저장 요청으로는 한 번만 띄운다.
     * summary: NONE(요약 안 바꿈) · SAVED(처음 저장) · REPLACED(교체). replayed: 같은 요청의 재전송 결과.
     */
    public static final class Saved {
        public static final String CREATED = "CREATED";
        public static final String SUMMARY_NONE = "NONE";
        public static final String SUMMARY_SAVED = "SAVED";
        public static final String SUMMARY_REPLACED = "REPLACED";

        public final String result;
        public final String storyId;
        public final String siteId;
        public final String acquiredAt;
        public final String summary;
        public final boolean replayed;

        public Saved(String result, String storyId, String siteId, String acquiredAt, String summary,
                     boolean replayed) {
            this.result = result;
            this.storyId = storyId;
            this.siteId = siteId;
            this.acquiredAt = acquiredAt;
            this.summary = summary;
            this.replayed = replayed;
        }

        public boolean created() {
            return CREATED.equals(result);
        }

        public boolean summaryChanged() {
            return SUMMARY_SAVED.equals(summary) || SUMMARY_REPLACED.equals(summary);
        }
    }

    /** 출처 하나 (요약 미리보기). 원문 링크는 SourceLink.canOpen을 통과할 때만 연다. */
    public static final class PreviewSource {
        public final String sourceId;
        @Nullable public final String title;
        @Nullable public final String publisher;
        @Nullable public final String url;

        public PreviewSource(String sourceId, @Nullable String title, @Nullable String publisher, @Nullable String url) {
            this.sourceId = sourceId;
            this.title = title;
            this.publisher = publisher;
            this.url = url;
        }
    }

    /**
     * 서버가 만든 대화 요약 미리보기 (AI_SUMMARY_REPORT_API.md · 근거 문장 최대 3개 발췌).
     * 미리보기만으로는 저장되지 않는다. 저장할 때는 previewId만 보낸다 (본문 · 출처를 앱이 보내지 않음).
     */
    public static final class SummaryPreview {
        public final String previewId;
        public final String storyId;
        public final String text;
        public final List<PreviewSource> sources;
        public final String expiresAt;

        public SummaryPreview(String previewId, String storyId, String text, List<PreviewSource> sources,
                              String expiresAt) {
            this.previewId = previewId;
            this.storyId = storyId;
            this.text = text;
            this.sources = Collections.unmodifiableList(sources);
            this.expiresAt = expiresAt;
        }
    }
}

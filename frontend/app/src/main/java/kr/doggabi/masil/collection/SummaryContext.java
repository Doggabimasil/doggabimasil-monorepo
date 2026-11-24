package kr.doggabi.masil.collection;

import androidx.annotation.Nullable;

import java.util.Objects;

/**
 * 대화 요약 미리보기를 만들 대화 문맥. 실제 질문에 쓴 context · session · 장소 · 이야기를 그대로 쓴다.
 * 이야기 ID는 변환하지 않는다: 질문 이야기와 도감 이야기가 다르면 요약을 만들지 않는다.
 */
final class SummaryContext {
    final String uid;
    final String contextId;
    final String chatSessionId;
    final String siteId;
    final String storyId;
    /** 요약에 담을 답변의 언어(en·zh-CN). 한국어는 null이며 요청에 넣지 않는다. */
    @Nullable final String language;

    SummaryContext(String uid, String contextId, String chatSessionId, String siteId, String storyId) {
        this(uid, contextId, chatSessionId, siteId, storyId, null);
    }

    SummaryContext(String uid, String contextId, String chatSessionId, String siteId, String storyId,
                   @Nullable String language) {
        this.uid = uid;
        this.contextId = contextId;
        this.chatSessionId = chatSessionId;
        this.siteId = siteId;
        this.storyId = storyId;
        this.language = language;
    }

    /** 도감 이야기와 같은 이야기 · 장소의 대화인지 (임의 변환 금지). */
    boolean matches(String siteId, String storyId) {
        return this.siteId.equals(siteId) && this.storyId.equals(storyId);
    }
    boolean sameConversation(SummaryContext other) {
        return uid.equals(other.uid) && contextId.equals(other.contextId)
                && chatSessionId.equals(other.chatSessionId) && siteId.equals(other.siteId)
                && storyId.equals(other.storyId) && Objects.equals(language, other.language);
    }

}

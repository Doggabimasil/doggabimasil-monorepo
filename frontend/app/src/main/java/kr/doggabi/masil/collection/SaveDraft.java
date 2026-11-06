package kr.doggabi.masil.collection;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 로그인하고 저장으로 돌아오는 초안 (민섭 2번).
 * 비회원이 「도감에 담기」를 고르면 그 순간의 청취 구간을 복사해 두고 로그인 화면으로 보낸다.
 * 처음 로그인한 뒤 해설 화면으로 돌아오면 같은 이야기로 다시 묻고, 취소하면 저장하지 않는다.
 * <ul>
 *   <li>앱 메모리에만 두고 30분이 지나면 버린다</li>
 *   <li>로그인 전(다른 UID)의 질문 대화는 요약으로 가져오지 않는다 → 초안은 이야기만 저장</li>
 *   <li>로그인하지 않고 돌아오면 버린다 (같은 세션의 청취 기록은 그대로 남아 다시 고를 수 있다)</li>
 * </ul>
 */
final class SaveDraft {

    static final long LIFETIME_MS = 30 * 60_000L;

    private static SaveDraft pending;

    final StoryRef story;
    final long durationMs;
    final List<long[]> segments;
    final int percent;
    final long createdAtMs;

    SaveDraft(StoryRef story, long durationMs, List<long[]> segments, int percent, long createdAtMs) {
        this.story = story;
        this.durationMs = durationMs;
        List<long[]> copy = new ArrayList<>(segments.size());
        for (long[] s : segments) copy.add(new long[] {s[0], s[1]});
        this.segments = Collections.unmodifiableList(copy);
        this.percent = percent;
        this.createdAtMs = createdAtMs;
    }

    static synchronized void put(SaveDraft draft) {
        pending = draft;
    }

    /** 살아 있는 초안을 꺼낸다(꺼내면 지워진다). 30분이 지났으면 null. */
    @Nullable
    static synchronized SaveDraft take(long nowMs) {
        SaveDraft draft = pending;
        pending = null;
        if (draft == null || nowMs - draft.createdAtMs > LIFETIME_MS || nowMs < draft.createdAtMs) return null;
        return draft;
    }

    static synchronized boolean exists() {
        return pending != null;
    }

    static synchronized void clear() {
        pending = null;
    }

    /** 초안을 처음 로그인한 회원의 저장 요청으로 바꾼다. 청취 기록과 연결하지 않는다(token 0). */
    SaveAttempt toAttempt(String memberUid) {
        return SaveAttempt.storyOnly(memberUid, story.storyId, durationMs, segments, 0);
    }
}

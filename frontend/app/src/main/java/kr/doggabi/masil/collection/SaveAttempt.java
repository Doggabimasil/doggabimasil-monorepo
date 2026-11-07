package kr.doggabi.masil.collection;

import androidx.annotation.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * 「도감에 담기」 한 번 = 저장 요청 하나 (민섭 6번 · 공통 D05).
 * <ul>
 *   <li>saveRequestId와 보낼 내용(청취 구간 복사본 · 모드 · 미리보기 ID · 교체 확인)을 처음 만들 때 고정한다</li>
 *   <li>통신 실패 뒤 재시도 · 두 번 탭은 이 객체를 그대로 다시 보낸다 → 서버가 처음 결과를 replayed로 돌려준다</li>
 *   <li>획득 팝업은 이 요청으로 한 번만 띄운다</li>
 * </ul>
 */
final class SaveAttempt {

    static final String STORY_ONLY = "STORY_ONLY";
    static final String WITH_SUMMARY = "WITH_SUMMARY";

    final String saveRequestId;
    /** 저장을 고른 회원. 응답이 왔을 때 회원이 바뀌었으면 결과를 화면에 보여 주지 않는다. */
    final String uid;
    final String storyId;
    final long durationMs;
    final List<long[]> segments;
    final String mode;
    @Nullable final String previewId;
    final boolean replaceConfirmed;
    /** 이 저장의 청취 기록 (ListeningTracker.token). 로그인 복귀 초안처럼 기록이 없으면 0. */
    final long trackerToken;

    private boolean inFlight;
    private boolean popupShown;

    private SaveAttempt(String saveRequestId, String uid, String storyId, long durationMs, List<long[]> segments,
                        String mode, @Nullable String previewId, boolean replaceConfirmed, long trackerToken) {
        this.saveRequestId = saveRequestId;
        this.uid = uid;
        this.storyId = storyId;
        this.durationMs = durationMs;
        this.segments = Collections.unmodifiableList(copy(segments));
        this.mode = mode;
        this.previewId = previewId;
        this.replaceConfirmed = replaceConfirmed;
        this.trackerToken = trackerToken;
    }

    static SaveAttempt storyOnly(String uid, String storyId, long durationMs, List<long[]> segments, long trackerToken) {
        return new SaveAttempt(UUID.randomUUID().toString(), uid, storyId, durationMs, segments, STORY_ONLY, null,
                false, trackerToken);
    }

    static SaveAttempt withSummary(String uid, String storyId, long durationMs, List<long[]> segments,
                                   long trackerToken, String previewId) {
        return new SaveAttempt(UUID.randomUUID().toString(), uid, storyId, durationMs, segments, WITH_SUMMARY,
                Objects.requireNonNull(previewId), false, trackerToken);
    }

    /**
     * 「기존 요약을 바꿀까요?」에서 바꾸기. 409는 서버에 기록되지 않으므로 같은 요청 ID로 교체 확인만 더해 보낸다.
     */
    SaveAttempt confirmReplace() {
        return new SaveAttempt(saveRequestId, uid, storyId, durationMs, segments, mode, previewId, true, trackerToken);
    }

    /** 같은 회원 · 이야기 · 모드 · 미리보기의 저장인지 (결과를 모르는 요청을 다시 쓸 때). */
    boolean sameSave(String uid, String storyId, String mode, @Nullable String previewId) {
        return this.uid.equals(uid) && this.storyId.equals(storyId) && this.mode.equals(mode)
                && Objects.equals(this.previewId, previewId);
    }

    /** 이미 보내는 중이면 false (두 번 탭해도 한 번만 보낸다). */
    synchronized boolean begin() {
        if (inFlight) return false;
        inFlight = true;
        return true;
    }

    synchronized void finish() {
        inFlight = false;
    }

    /** Only a first, non-replayed creation response may present the acquisition popup. */
    synchronized boolean claimPopup(boolean replayed) {
        if (replayed) { popupShown = true; return false; }
        if (popupShown) return false;
        popupShown = true;
        return true;
    }

    private static List<long[]> copy(List<long[]> segments) {
        List<long[]> out = new ArrayList<>(segments.size());
        for (long[] s : segments) out.add(new long[] {s[0], s[1]});
        return out;
    }
}

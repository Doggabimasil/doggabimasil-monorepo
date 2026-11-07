package kr.doggabi.masil.narration;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 불러오는 중 재생 예약 (#52 리뷰: LOADING 중 이탈 → READY에서 저절로 재생되면 안 된다). */
public class PendingPlayTest {

    @Test
    public void requestedWhileLoadingPlaysOnceWhenReady() {
        PendingPlay p = new PendingPlay();
        p.request();                    // 주제 카드 누름 (LOADING)
        assertTrue(p.consumeOnReady()); // READY → 재생
        assertFalse(p.consumeOnReady()); // 다음 READY에는 다시 재생하지 않음
    }

    @Test
    public void leavingWhileLoadingCancelsPlaybackOnReady() {
        PendingPlay p = new PendingPlay();
        p.request();                     // 주제 카드 누름 (LOADING)
        p.cancel();                      // 홈으로 나감 (onStop → pausePlayback)
        assertFalse(p.consumeOnReady()); // READY가 와도 재생하지 않음
    }

    @Test
    public void openingQuestionWhileLoadingCancelsPlaybackOnReady() {
        PendingPlay p = new PendingPlay();
        p.request();
        p.cancel();                      // 질문 화면 전환 (cancelPendingPlay)
        assertFalse(p.isPending());
        assertFalse(p.consumeOnReady());
    }

    @Test
    public void requestingAgainAfterCancelPlays() {
        PendingPlay p = new PendingPlay();
        p.request();
        p.cancel();
        p.request();                     // 돌아와서 다시 누름
        assertTrue(p.consumeOnReady());
    }
}

package kr.doggabi.masil.collection;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

/** 같은 저장의 재시도는 같은 요청 ID · 같은 내용, 획득 팝업은 한 번 (민섭 6번). */
public class SaveAttemptTest {

    @Test
    public void listeningIsCopiedWhenTheSaveIsChosen() {
        List<long[]> segments = new ArrayList<>();
        segments.add(new long[] {0, 8_000});
        SaveAttempt attempt = SaveAttempt.storyOnly("u1", "JEONGNEUNG-01", 10_000, segments, 3);
        segments.get(0)[1] = 9_000;                 // 이후에 더 들어도
        segments.add(new long[] {9_500, 10_000});
        assertEquals(1, attempt.segments.size());   // 재시도 본문은 처음 고른 그대로
        assertEquals(8_000, attempt.segments.get(0)[1]);
    }

    @Test
    public void doubleTapSendsOnceAndPopupIsClaimedOnce() {
        SaveAttempt attempt = SaveAttempt.storyOnly("u1", "JEONGNEUNG-01", 10_000, new ArrayList<>(), 3);
        assertTrue(attempt.begin());
        assertFalse(attempt.begin());   // 보내는 중 두 번째 탭
        attempt.finish();
        assertTrue(attempt.begin());    // 결과를 모를 때의 재시도
        attempt.finish();
        assertTrue(attempt.claimPopup(false));
        assertFalse(attempt.claimPopup(false)); // 재전송 결과(replayed)로 다시 CREATED여도 팝업 없음
    }

    @Test
    public void newChoiceGetsANewIdButReplaceConfirmKeepsIt() {
        SaveAttempt a = SaveAttempt.storyOnly("u1", "JEONGNEUNG-01", 10_000, new ArrayList<>(), 3);
        SaveAttempt b = SaveAttempt.storyOnly("u1", "JEONGNEUNG-01", 10_000, new ArrayList<>(), 3);
        assertNotEquals(a.saveRequestId, b.saveRequestId);
        SaveAttempt summary = SaveAttempt.withSummary("u1", "JEONGNEUNG-01", 10_000, new ArrayList<>(), 3, "p1");
        assertEquals(summary.saveRequestId, summary.confirmReplace().saveRequestId);
        assertTrue(summary.sameSave("u1", "JEONGNEUNG-01", SaveAttempt.WITH_SUMMARY, "p1"));
        assertFalse(summary.sameSave("u2", "JEONGNEUNG-01", SaveAttempt.WITH_SUMMARY, "p1"));
        assertFalse(summary.sameSave("u1", "JEONGNEUNG-01", SaveAttempt.STORY_ONLY, null));
    }
    @org.junit.Test public void replayedCreationNeverClaimsThePopupEvenWhenInitialResponseWasLost() {
        SaveAttempt attempt = SaveAttempt.storyOnly("member", "story", 10000, java.util.Collections.emptyList(), 1);
        org.junit.Assert.assertFalse(attempt.claimPopup(true));
        org.junit.Assert.assertFalse(attempt.claimPopup(true));
        org.junit.Assert.assertFalse(attempt.claimPopup(false)); // Even a delayed initial response cannot revive the popup.
    }

}
